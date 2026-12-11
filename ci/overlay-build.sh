#!/usr/bin/env bash
# Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
# Overlay build, used by the AI agents that develop Quakesphere: the sealed build box only sees a small folder of
# changed files, so this script downloads the published repo at a pinned commit, lays the changed files over
# it, applies an optional one-off patch script, records exactly what changed (and saves the changed source files
# byte for byte, so they can be committed as built), and then runs the normal headless build (ci/build-headless.sh).
#   BASE_REPO  owner/name on GitHub          (default munimtechnologies/quakesphere)
#   BASE_SHA   commit the changes apply to    (default below; the commit the overlay was written against)
#   OVERLAY    folder holding the changed files at their repo paths (default /work)
#   OUT        where every report goes (default /out)
set -u
BASE_REPO=${BASE_REPO:-munimtechnologies/quakesphere}
BASE_SHA=${BASE_SHA:-9a19d0c1ade3d5d29d03935102ae14137cccf23d}
OVERLAY=${OVERLAY:-/work}
OUT=${OUT:-/out}
mkdir -p "$OUT"
REPORT="$OUT/overlay.txt"
: > "$REPORT"

# The base tree, from three sources in turn (codeload, the GitHub API tarball, git), so one outage does not
# waste a queued build.
fetch_base() {
  rm -rf /tmp/base && mkdir -p /tmp/base
  curl -fsSL --retry 3 -o /tmp/base.tgz "https://codeload.github.com/$BASE_REPO/tar.gz/$BASE_SHA" \
    && tar -xzf /tmp/base.tgz -C /tmp/base --strip-components=1 && return 0
  echo "codeload failed; trying api.github.com" | tee -a "$REPORT"
  rm -rf /tmp/base && mkdir -p /tmp/base
  curl -fsSL --retry 3 -o /tmp/base.tgz "https://api.github.com/repos/$BASE_REPO/tarball/$BASE_SHA" \
    && tar -xzf /tmp/base.tgz -C /tmp/base --strip-components=1 && return 0
  echo "api tarball failed; trying git" | tee -a "$REPORT"
  rm -rf /tmp/base
  command -v git > /dev/null || (apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y -qq git > /dev/null)
  git init -q /tmp/base && git -C /tmp/base fetch -q --depth 1 "https://github.com/$BASE_REPO.git" "$BASE_SHA" \
    && git -C /tmp/base checkout -q FETCH_HEAD && rm -rf /tmp/base/.git && return 0
  return 1
}
fetch_base
RC=$?
echo "BASE $BASE_REPO@$BASE_SHA rc=$RC files=$(find /tmp/base -type f 2>/dev/null | wc -l)" | tee -a "$REPORT"
if [ "$RC" != "0" ] || [ ! -f /tmp/base/ci/build-headless.sh ]; then
  echo "RESULT base tree unavailable; nothing built" | tee -a "$REPORT" "$OUT/steps.txt"
  exit 0
fi
# A pristine copy, to diff against after the overlay and the patch.
rm -rf /tmp/base-orig && cp -r /tmp/base /tmp/base-orig

# Every overlaid file, marked new or changed against the base.
( cd "$OVERLAY" && find . -type f | sed 's#^\./##' | sort ) | while read -r F; do
  if [ -f "/tmp/base/$F" ]; then
    if cmp -s "$OVERLAY/$F" "/tmp/base/$F"; then echo "same    $F"; else echo "changed $F"; fi
  else
    echo "new     $F"
  fi
done | tee -a "$REPORT"
cp -r "$OVERLAY/." /tmp/base/
echo "OVERLAY rc=$?" | tee -a "$REPORT"

# One-off source patch: ci/overlay-patch.sh in the overlay runs inside the base tree (and is then removed from
# it). It lets a small fix be built without copying a whole file by hand.
if [ -f "$OVERLAY/ci/overlay-patch.sh" ]; then
  sed 's/\r$//' "$OVERLAY/ci/overlay-patch.sh" > /tmp/overlay-patch.sh
  ( cd /tmp/base && bash /tmp/overlay-patch.sh ) 2>&1 | tee -a "$REPORT"
  rm -f /tmp/base/ci/overlay-patch.sh
fi

# Save every app source file the overlay or the patch changed under $OUT/src (exact bytes, as built), plus one
# unified diff of the whole tree, so the change can be reviewed and committed exactly as it was compiled.
( cd /tmp/base && find app -type f \( -name '*.kt' -o -name '*.kts' -o -name '*.xml' -o -name '*.pro' \) | sort ) | while read -r F; do
  if [ ! -f "/tmp/base-orig/$F" ] || ! cmp -s "/tmp/base-orig/$F" "/tmp/base/$F"; then
    mkdir -p "$OUT/src/$(dirname "$F")" && cp "/tmp/base/$F" "$OUT/src/$F" && echo "saved   src/$F"
  fi
done | tee -a "$REPORT"
diff -ru /tmp/base-orig /tmp/base > "$OUT/overlay.diff" 2>&1
echo "DIFF lines=$(wc -l < "$OUT/overlay.diff") (overlay.diff)" | tee -a "$REPORT"
rm -rf /tmp/base-orig

# The demo-video kit (ci/demo) needs an emulator to record, but its shot list, timing checks and caption file
# can be tested here: a syntax check and a dry run that touches no device. Never fatal for the build.
if [ -f /tmp/base/ci/demo/record-demo.sh ]; then
  {
    sed 's/\r$//' /tmp/base/ci/demo/record-demo.sh > /tmp/record-demo.sh
    sed 's/\r$//' /tmp/base/ci/demo/shots.txt > /tmp/demo-shots.txt
    bash -n /tmp/record-demo.sh && echo "SYNTAX ok"
    DRY_RUN=1 OUT=/tmp/demo-dry SHOTS=/tmp/demo-shots.txt APK=/nonexistent.apk bash /tmp/record-demo.sh
    echo "DRY RUN rc=$?"
    echo "== shot-log.tsv"; cat /tmp/demo-dry/shot-log.tsv 2>/dev/null
    echo "== demo.srt"; cat /tmp/demo-dry/demo.srt 2>/dev/null
  } > "$OUT/demo-dryrun.txt" 2>&1
  echo "DEMO $(grep -E '^(SYNTAX|DRY RUN)' "$OUT/demo-dryrun.txt" | tr '\n' ' ')(demo-dryrun.txt)" | tee -a "$REPORT"
  rm -rf /tmp/demo-dry
fi

# Fit Gradle to the container. The repo's gradle.properties asks for a 1.5 GB heap, which is right for a
# desktop but can push a small CI box (under 2.9 GB) into the OOM killer. Read the cgroup limit and shrink the
# heap and worker count when the box is small. Only the build copy is changed, never the repo.
LIMIT_B=$(cat /sys/fs/cgroup/memory.max 2>/dev/null || cat /sys/fs/cgroup/memory/memory.limit_in_bytes 2>/dev/null || echo max)
case "$LIMIT_B" in ''|max|*[!0-9]*) LIMIT_MB=0 ;; *) LIMIT_MB=$((LIMIT_B / 1048576)) ;; esac
if [ "$LIMIT_MB" -gt 0 ] && [ "$LIMIT_MB" -lt 2900 ]; then
  sed -i 's/^org.gradle.jvmargs=.*/org.gradle.jvmargs=-Xmx1152m -XX:MaxMetaspaceSize=384m -XX:ReservedCodeCacheSize=128m -Dfile.encoding=UTF-8/; s/^org.gradle.workers.max=.*/org.gradle.workers.max=1/' /tmp/base/gradle.properties
  echo "MEMORY limit=${LIMIT_MB}MB: gradle heap 1152m, 1 worker" | tee -a "$REPORT"
else
  echo "MEMORY limit=${LIMIT_MB}MB (0 = none found): gradle.properties unchanged" | tee -a "$REPORT"
fi
export GRADLE_OPTS="-Xmx128m -Xss1m"

# Gradle daemons that were already running before this build belong to someone else (on a shared machine,
# another build): note their PIDs so they are left alone at the end.
DAEMONS_BEFORE=$(pgrep -f GradleDaemon 2>/dev/null | sort | tr '\n' ' ')
echo "DAEMONS before=[${DAEMONS_BEFORE}]" | tee -a "$REPORT"

# Hand over to the normal build; it writes steps.txt, test results, the APK and the API dump to $OUT.
sed 's/\r$//' /tmp/base/ci/build-headless.sh > /tmp/build-headless.sh
SRC=/tmp/base OUT="$OUT" bash /tmp/build-headless.sh
# Stop only the Gradle daemons this build started, by PID, so the next build in the same box starts with its
# memory free and a build running beside this one on a shared machine keeps its own daemon. (Until 2026-12-11
# this was `pkill -f GradleDaemon`, which killed every daemon on the host.)
KILLED=""
for PID in $(pgrep -f GradleDaemon 2>/dev/null); do
  case " ${DAEMONS_BEFORE}" in *" $PID "*) ;; *) kill "$PID" 2>/dev/null && KILLED="$KILLED$PID " ;; esac
done
echo "DAEMONS killed=[${KILLED}] left=[$(pgrep -f GradleDaemon 2>/dev/null | sort | tr '\n' ' ')]" | tee -a "$REPORT"
exit 0
