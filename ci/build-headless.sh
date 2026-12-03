#!/usr/bin/env bash
# Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
# Headless build of Quakesphere in a plain Linux container (no Android Studio, no PICO plugin):
#   1. install the Android SDK command-line tools and Gradle (cached on /data when writable),
#   2. bundle the USGS catalogue (every M6+ earthquake since 2000) and the PB2002 plate boundaries into the
#      app's assets,
#   3. run the JVM unit tests (one of them writes a data report and the guided tour's narration)
#      and assemble the debug APK against PICO Spatial SDK 6.3.4,
#   4. if that build fails, try again against SDK 6.2.8 so the two error lists can be compared,
#   5. on any outcome, write logs, the APK, and a javap dump of the PICO SDK API to $OUT.
# Every stage logs "STAGE <name> rc=<n>" to $OUT/steps.txt and the script keeps going.
set -u
SRC=${SRC:-/work}
OUT=${OUT:-/out}
mkdir -p "$OUT"
STEPS="$OUT/steps.txt"
: > "$STEPS"
log() { echo "$*" | tee -a "$STEPS"; }

CACHE=/data/pico-cache
if ! (mkdir -p "$CACHE" && touch "$CACHE/.w") 2>/dev/null; then CACHE="$HOME/pico-cache"; mkdir -p "$CACHE"; fi
log "CACHE $CACHE"
export ANDROID_HOME="$CACHE/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_USER_HOME="$CACHE/gradle-home"
GRADLE_VER=8.10.2
GRADLE="$CACHE/gradle-$GRADLE_VER/bin/gradle"
CMDLINE_ZIP=commandlinetools-linux-11076708_latest.zip
CAT_END=${CAT_END:-2026-12-02}
# PB2002 plate boundaries (Bird 2003) as GeoJSON, pinned to a commit of github.com/fraxen/tectonicplates
# (ODC-By 1.0; credit Hugo Ahlenius, Nordpil and Peter Bird).
PLATES_SHA=${PLATES_SHA:-339b0c56563c118307b1f4542703047f5f698fae}
java -version 2>&1 | head -1 | tee -a "$STEPS"

# --- toolchain ---
if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  curl -fsSL -o /tmp/cl.zip "https://dl.google.com/android/repository/$CMDLINE_ZIP" \
    && unzip -q /tmp/cl.zip -d /tmp/cl && rm -rf "$ANDROID_HOME/cmdline-tools/latest" \
    && mv /tmp/cl/cmdline-tools "$ANDROID_HOME/cmdline-tools/latest"
  log "STAGE cmdline-tools rc=$?"
fi
SDKM="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
# Standard Android SDK licence acceptance for a CI build (Google's Android SDK licence).
yes 2>/dev/null | "$SDKM" --licenses > "$OUT/sdk_licenses.txt" 2>&1
"$SDKM" "platforms;android-35" "build-tools;35.0.0" "platform-tools" > "$OUT/sdkmanager.txt" 2>&1
log "STAGE sdk-packages rc=$?"
if [ ! -x "$GRADLE" ]; then
  curl -fsSL -o /tmp/g.zip "https://services.gradle.org/distributions/gradle-$GRADLE_VER-bin.zip" \
    && unzip -q /tmp/g.zip -d "$CACHE"
  log "STAGE gradle-download rc=$?"
fi

# --- project copy ---
rm -rf /tmp/qs && cp -r "$SRC" /tmp/qs
rm -rf /tmp/qs/app/build /tmp/qs/build /tmp/qs/.gradle
echo "sdk.dir=$ANDROID_HOME" > /tmp/qs/local.properties

# --- data: USGS ComCat, public domain ---
ASSETS=/tmp/qs/app/src/main/assets
mkdir -p "$ASSETS"
CAT="$ASSETS/catalog_m6_2000_2026.csv"
if [ -s "$SRC/app/src/main/assets/catalog_m6_2000_2026.csv" ]; then
  log "STAGE catalog-bundled-in-repo rc=0"
else
  URL="https://earthquake.usgs.gov/fdsnws/event/1/query?format=csv&starttime=2000-01-01&endtime=$CAT_END&minmagnitude=6&eventtype=earthquake&orderby=time-asc"
  curl -fsSL --retry 3 -o "$CAT" "$URL"
  log "STAGE catalog-download rc=$? rows=$(($(wc -l < "$CAT" 2>/dev/null || echo 1) - 1))"
fi
mkdir -p "$OUT/data" && cp "$CAT" "$OUT/data/" 2>/dev/null
sha256sum "$CAT" 2>/dev/null | tee -a "$STEPS"

# --- data: PB2002 plate boundaries (optional: without them the app shows no boundaries) ---
PLATES="$ASSETS/pb2002_boundaries.json"
if [ -s "$SRC/app/src/main/assets/pb2002_boundaries.json" ]; then
  log "STAGE plates-bundled-in-repo rc=0"
else
  curl -fsSL --retry 3 -o "$PLATES" \
    "https://raw.githubusercontent.com/fraxen/tectonicplates/$PLATES_SHA/GeoJSON/PB2002_boundaries.json"
  RC_P=$?
  # A failed download must not leave a broken file in the APK.
  if [ "$RC_P" != "0" ] || ! grep -q '"FeatureCollection"' "$PLATES" 2>/dev/null; then rm -f "$PLATES"; fi
  log "STAGE plates-download rc=$RC_P bytes=$(wc -c < "$PLATES" 2>/dev/null || echo 0) features=$(grep -o '"Feature"' "$PLATES" 2>/dev/null | wc -l)"
fi
[ -f "$PLATES" ] && cp "$PLATES" "$OUT/data/" && sha256sum "$PLATES" | tee -a "$STEPS"

# --- tests + build (primary: SDK 6.3.4 from gradle.properties) ---
( cd /tmp/qs && "$GRADLE" --no-daemon --console=plain :app:testDebugUnitTest ) > "$OUT/test.txt" 2>&1
RC_T=$?
log "STAGE unit-tests rc=$RC_T"
mkdir -p "$OUT/test-results"
cp -r /tmp/qs/app/build/test-results/testDebugUnitTest/. "$OUT/test-results/" 2>/dev/null
grep -hoE 'tests="[0-9]+" skipped="[0-9]+" failures="[0-9]+" errors="[0-9]+"' "$OUT"/test-results/*.xml 2>/dev/null | tee -a "$STEPS"
grep -hE '^(e|w): ' "$OUT/test.txt" > "$OUT/test_compile_messages.txt" 2>/dev/null
# The data report and tour narration written by CatalogReportTest (absent if the tests did not compile).
cp /tmp/qs/app/build/quakesphere-data-report.txt "$OUT/data/" 2>/dev/null
log "STAGE data-report rc=$?"

( cd /tmp/qs && "$GRADLE" --no-daemon --console=plain :app:assembleDebug ) > "$OUT/build.txt" 2>&1
RC_B=$?
log "STAGE assembleDebug sdk=6.3.4 rc=$RC_B"
grep -E '^e: ' "$OUT/build.txt" > "$OUT/compile_errors.txt" 2>/dev/null
grep -E '^w: ' "$OUT/build.txt" > "$OUT/compile_warnings.txt" 2>/dev/null
log "compile errors: $(wc -l < "$OUT/compile_errors.txt") warnings: $(wc -l < "$OUT/compile_warnings.txt")"
grep -E 'Could not (resolve|find)|What went wrong' -A4 "$OUT/build.txt" > "$OUT/build_failure_summary.txt" 2>/dev/null

mkdir -p "$OUT/apk"
APK=$(ls /tmp/qs/app/build/outputs/apk/debug/*.apk 2>/dev/null | head -1)
if [ -n "$APK" ]; then
  cp "$APK" "$OUT/apk/quakesphere-debug.apk"
  sha256sum "$OUT/apk/quakesphere-debug.apk" | tee -a "$STEPS"
  ls -l "$OUT/apk/quakesphere-debug.apk" | tee -a "$STEPS"
  "$ANDROID_HOME/build-tools/35.0.0/aapt2" dump badging "$APK" > "$OUT/apk/badging.txt" 2>&1
  unzip -l "$APK" > "$OUT/apk/listing.txt" 2>&1
fi
MM=$(find /tmp/qs/app/build/intermediates -path '*merged_manifest*' -name AndroidManifest.xml 2>/dev/null | head -1)
[ -n "$MM" ] && cp "$MM" "$OUT/apk/merged_AndroidManifest.xml"

# --- fallback: the same source against SDK 6.2.8, only when 6.3.4 failed ---
RC_F=skipped
if [ "$RC_B" != "0" ]; then
  ( cd /tmp/qs && "$GRADLE" --no-daemon --console=plain -PspatialBom=6.2.8 :app:assembleDebug ) > "$OUT/build-6.2.8.txt" 2>&1
  RC_F=$?
  log "STAGE assembleDebug sdk=6.2.8 rc=$RC_F"
  grep -E '^e: ' "$OUT/build-6.2.8.txt" > "$OUT/compile_errors-6.2.8.txt" 2>/dev/null
  log "compile errors (6.2.8): $(wc -l < "$OUT/compile_errors-6.2.8.txt")"
  APK=$(ls /tmp/qs/app/build/outputs/apk/debug/*.apk 2>/dev/null | head -1)
  [ -n "$APK" ] && cp "$APK" "$OUT/apk/quakesphere-debug-sdk6.2.8.apk"
fi

# --- javap dump of the PICO SDK API actually resolved (to fix compile errors next iteration) ---
mkdir -p "$OUT/api" /tmp/api
find "$GRADLE_USER_HOME/caches/modules-2/files-2.1" -path '*com.pico.spatial*' -name '*.aar' 2>/dev/null | while read -r AAR; do
  NAME=$(basename "$AAR" .aar)
  D=/tmp/api/$NAME; mkdir -p "$D"
  (cd "$D" && unzip -q -o "$AAR" classes.jar AndroidManifest.xml 2>/dev/null)
  [ -f "$D/AndroidManifest.xml" ] && cp "$D/AndroidManifest.xml" "$OUT/api/$NAME.AndroidManifest.xml"
  [ -f "$D/classes.jar" ] || continue
  unzip -Z1 "$D/classes.jar" | grep '\.class$' | grep -v '\$[0-9]' | sed 's/\.class$//; s#/#.#g' > "$OUT/api/$NAME.classes.txt"
  grep -v '^$' "$OUT/api/$NAME.classes.txt" | xargs -r -n 200 javap -public -cp "$D/classes.jar" > "$OUT/api/$NAME.api.txt" 2>&1
  log "api $NAME classes=$(wc -l < "$OUT/api/$NAME.classes.txt")"
done

du -sh "$CACHE" 2>/dev/null | tee -a "$STEPS"
log "RESULT tests=$RC_T build=$RC_B fallback=$RC_F"
exit 0
