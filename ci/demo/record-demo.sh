#!/usr/bin/env bash
# Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
#
# Records the contest demo video on the PICO Emulator (or a headset) with PICO's own CLI, driven by a shot
# list, so the video can be re-made exactly after every new build. The same script is used by Quakesphere and
# Starhold; everything app-specific is in the shot list (ci/demo/shots.txt).
#
# What it does, in order (the deployment order of PICO's pico-emulator-usage skill, scenario 3):
#   1. picks the device (DEVICE, or the only device adb sees), saves `pico-cli --help` output for the commands
#      it uses, stops any old instance, installs the APK with --replace (stops here if that fails), checks
#      `app info`, clears logcat, launches the app and waits for the app's own "scene ready" log line;
#   2. takes a still of the first frame (before.png) so a person or an agent can check the framing and pick
#      tap coordinates before anything is recorded;
#   3. starts the recorder (`pico-cli capture record --time --out`, or `adb shell screenrecord` with
#      RECORDER=adb) and, optionally, a host audio recorder (AUDIO_CMD), then plays the shot list on time:
#      debug broadcasts to the app, real eye-hand taps through the emulator (REAL_TAPS=1, PICO Emulator 6.3.0+)
#      and captions;
#   4. writes shot-log.tsv (planned and actual time of every shot) and demo.srt (the captions, timed from the
#      actual shot times), muxes the audio in and checks the length with ffmpeg/ffprobe when they are present,
#      and saves the app's log and errors.
#
# PICO's recorder writes video only ("Recordings have no audio track", capture-camera skill), so the app's
# sound has to be captured on the host: set AUDIO_CMD to a command that records host audio to
# "$OUT/audio.wav" until it is stopped; $OUT is set for it (see docs/demo-video.md for examples).
#
# Settings (environment):
#   APK          debug APK to install            (default app/build/outputs/apk/debug/app-debug.apk)
#   SHOTS        shot list                       (default: shots.txt next to this script)
#   OUT          output folder                   (default demo-out)
#   DEVICE       adb serial                      (default: the only device adb lists)
#   RECORDER     pico | adb                      (default pico)
#   REAL_TAPS    1 = send the shot list's eye-hand taps; 0 = log them as skipped (default 0)
#   AUDIO_CMD    host audio recorder command     (default none: silent video)
#   BURN         1 = also write demo-captioned.mp4 with the captions burnt in (needs ffmpeg with libass)
#   DRY_RUN      1 = touch no device and wait for nothing; print the commands, write the log and captions
#
# Shot list format: one shot per line, "<seconds> <kind> [args]", in time order; '#' starts a comment.
#   <t> cmd <name> [arg ...]   debug broadcast: am broadcast -p <package> -a <package>.DEBUG --es cmd <name> --es arg "<arg ...>"
#   <t> tap <x> <y>            eye-hand pinch at normalised view coordinates (0..1 from the top left)
#   <t> caption <text>         caption from this time until the next caption (or the end); "caption -" clears it
#   <t> still <name>           current-view screenshot to <OUT>/<name>.png
#   <t> end                    the recording should end here (must be the last shot)
# and settings lines: "@package <id>", "@activity <.Class>", "@logtag <tag>", "@length <s>", "@lead <s>".
# Times count from the moment the recorder has had <lead> seconds to start.

set -u

HERE="$(cd "$(dirname "$0")" && pwd)"
APK="${APK:-app/build/outputs/apk/debug/app-debug.apk}"
SHOTS="${SHOTS:-$HERE/shots.txt}"
OUT="${OUT:-demo-out}"
DEVICE="${DEVICE:-}"
RECORDER="${RECORDER:-pico}"
REAL_TAPS="${REAL_TAPS:-0}"
AUDIO_CMD="${AUDIO_CMD:-}"
BURN="${BURN:-0}"
DRY_RUN="${DRY_RUN:-0}"

PKG=""
ACTIVITY=".app.LaunchActivity"
LOGTAG=""
LENGTH=175
LEAD=4

mkdir -p "$OUT"
LOG="$OUT/record-demo.log"
: > "$LOG"

say() { echo "[demo] $*" | tee -a "$LOG"; }
die() { say "STOP: $*"; exit 1; }

# Wall-clock seconds with milliseconds where the platform allows (perl is on macOS, Linux and Git Bash).
now() {
  perl -MTime::HiRes=time -e 'printf "%.3f\n", time' 2>/dev/null && return 0
  local t
  t=$(date +%s.%N 2>/dev/null)
  case "$t" in *N*|'') date +%s ;; *) echo "$t" ;; esac
}

# Runs a command, or only prints it in a dry run. Output goes to the log.
run() {
  if [ "$DRY_RUN" = "1" ]; then
    say "would run: $*"
    return 0
  fi
  say "run: $*"
  "$@" >> "$LOG" 2>&1
}

# Quotes one argument for the device's shell (adb shell joins its arguments into one command line).
shq() { printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")"; }

# HH:MM:SS,mmm for SubRip captions.
srt_time() {
  awk -v t="$1" 'BEGIN { if (t < 0) t = 0; ms = int(t * 1000 + 0.5);
    printf "%02d:%02d:%02d,%03d", int(ms / 3600000), int((ms % 3600000) / 60000), int((ms % 60000) / 1000), ms % 1000 }'
}

# ------------------------------------------------------------------------------------------- shot list

[ -f "$SHOTS" ] || die "no shot list at $SHOTS"
N=0
while IFS= read -r line || [ -n "$line" ]; do
  line=$(printf '%s' "$line" | sed 's/\r$//; s/#.*$//; s/[[:space:]][[:space:]]*/ /g; s/^ //; s/ $//')
  [ -z "$line" ] && continue
  case "$line" in
    @package\ *) PKG="${line#@package }"; continue ;;
    @activity\ *) ACTIVITY="${line#@activity }"; continue ;;
    @logtag\ *) LOGTAG="${line#@logtag }"; continue ;;
    @length\ *) LENGTH="${line#@length }"; continue ;;
    @lead\ *) LEAD="${line#@lead }"; continue ;;
  esac
  t="${line%% *}"
  rest="${line#* }"
  [ "$rest" = "$line" ] && rest=""
  kind="${rest%% *}"
  args="${rest#* }"
  [ "$args" = "$rest" ] && args=""
  case "$t" in ''|*[!0-9.]*) die "bad time '$t' in: $line" ;; esac
  case "$kind" in cmd|tap|caption|still|end) ;; *) die "unknown shot kind '$kind' in: $line" ;; esac
  if [ "$N" -gt 0 ] && awk -v a="$t" -v b="${ST[$((N - 1))]}" 'BEGIN { exit !(a < b) }'; then
    die "shots out of order at: $line"
  fi
  ST[$N]="$t"
  SK[$N]="$kind"
  SA[$N]="$args"
  N=$((N + 1))
done < "$SHOTS"

[ -n "$PKG" ] || die "the shot list has no @package line"
[ -n "$LOGTAG" ] || LOGTAG="$PKG"
[ "$N" -gt 0 ] || die "the shot list is empty"
LAST="${ST[$((N - 1))]}"
[ "${SK[$((N - 1))]}" = "end" ] || die "the last shot must be 'end'"
awk -v l="$LENGTH" 'BEGIN { exit !(l > 0 && l < 180) }' || die "@length $LENGTH: the contest's demo must stay under 3 minutes"
awk -v e="$LAST" -v d="$LEAD" -v l="$LENGTH" 'BEGIN { exit !(e + d <= l) }' \
  || die "the shots end at ${LAST}s; with ${LEAD}s lead that is past the ${LENGTH}s recording"
ACTION="$PKG.DEBUG"
say "shot list: $N shots, ends at ${LAST}s; recording ${LENGTH}s with ${LEAD}s lead; package $PKG"

# ------------------------------------------------------------------------------------------- device and app

if [ "$DRY_RUN" = "1" ]; then
  DEVICE="${DEVICE:-dry-run}"
else
  command -v pico-cli > /dev/null || die "pico-cli is not on the PATH (npm install -g @picoxr/pico-cli)"
  command -v adb > /dev/null || die "adb is not on the PATH"
  if [ -z "$DEVICE" ]; then
    COUNT=$(adb devices | awk 'NR > 1 && $2 == "device"' | wc -l | tr -d ' ')
    [ "$COUNT" = "1" ] || die "adb lists $COUNT devices; set DEVICE=<serial>"
    DEVICE=$(adb devices | awk 'NR > 1 && $2 == "device" { print $1; exit }')
  fi
  [ -f "$APK" ] || die "no APK at $APK"
  # The flags below follow PICO's published agent skills; keep the CLI's own help with every recording so a
  # changed flag is easy to spot.
  for c in "capture record" "capture screenshot" "emulator input tap" "app install" "app launch"; do
    # shellcheck disable=SC2086
    { echo "== pico-cli $c --help"; pico-cli $c --help 2>&1; } >> "$OUT/pico-cli-help.txt"
  done
fi
say "device $DEVICE"

run pico-cli app stop "$PKG" --device "$DEVICE" || true
run pico-cli app install "$APK" --replace --device "$DEVICE" || die "install failed; not launching (an old build could start instead)"
if [ "$DRY_RUN" != "1" ]; then
  pico-cli app info "$PKG" --device "$DEVICE" --format json > "$OUT/app-info.json" 2>&1 || true
fi
run adb -s "$DEVICE" logcat -c || true
run pico-cli app launch "$PKG" --activity "$ACTIVITY" --device "$DEVICE" || die "launch failed"

# Wait for the app's own signal, not a fixed sleep: "<tag>: scene ready: ..." is logged once the scene is built.
if [ "$DRY_RUN" != "1" ]; then
  READY=""
  for _ in $(seq 1 90); do
    READY=$(adb -s "$DEVICE" logcat -d -s "$LOGTAG" 2>/dev/null | grep -m1 "scene ready" || true)
    [ -n "$READY" ] && break
    sleep 1
  done
  [ -n "$READY" ] || die "no 'scene ready' line from $LOGTAG within 90 s; see: pico-cli app logcat --package $PKG --lines 200 --level E"
  say "app says: ${READY#*: }"
  sleep 2
fi
run pico-cli capture screenshot --device "$DEVICE" --out "$OUT/before.png" || say "first-frame still failed (not fatal)"

# ------------------------------------------------------------------------------------------- record

REC_PID=""
AUD_PID=""
TA=""
if [ -n "$AUDIO_CMD" ] && [ "$DRY_RUN" != "1" ]; then
  TA=$(now)
  # exec, so that stopping this process stops the recorder itself (ffmpeg then finishes the file cleanly).
  OUT="$OUT" sh -c "exec $AUDIO_CMD" >> "$LOG" 2>&1 &
  AUD_PID=$!
  say "host audio recorder started (pid $AUD_PID)"
fi
T0=$(now)
if [ "$DRY_RUN" = "1" ]; then
  say "would record ${LENGTH}s with $RECORDER"
elif [ "$RECORDER" = "adb" ]; then
  adb -s "$DEVICE" shell screenrecord --time-limit "$LENGTH" /sdcard/demo-raw.mp4 >> "$LOG" 2>&1 &
  REC_PID=$!
else
  pico-cli capture record --device "$DEVICE" --out "$OUT/demo-raw.mp4" --time "$LENGTH" --format json > "$OUT/record.json" 2>&1 &
  REC_PID=$!
fi
[ -n "$REC_PID" ] && say "recorder started (pid $REC_PID)"

printf 'planned_s\tactual_s\tkind\targs\n' > "$OUT/shot-log.tsv"
i=0
while [ "$i" -lt "$N" ]; do
  t="${ST[$i]}"
  kind="${SK[$i]}"
  args="${SA[$i]}"
  if [ "$DRY_RUN" != "1" ]; then
    WAIT=$(awk -v t0="$T0" -v d="$LEAD" -v t="$t" -v n="$(now)" 'BEGIN { w = t0 + d + t - n; printf "%.3f", (w > 0 ? w : 0) }')
    sleep "$WAIT"
    AT=$(awk -v t0="$T0" -v d="$LEAD" -v n="$(now)" 'BEGIN { printf "%.3f", n - t0 - d }')
  else
    AT="$t"
  fi
  case "$kind" in
    cmd)
      name="${args%% *}"
      carg="${args#* }"
      [ "$carg" = "$args" ] && carg=""
      if [ -n "$carg" ]; then
        run adb -s "$DEVICE" shell am broadcast -p "$PKG" -a "$ACTION" --es cmd "$name" --es arg "$(shq "$carg")" || say "broadcast failed: $args"
      else
        run adb -s "$DEVICE" shell am broadcast -p "$PKG" -a "$ACTION" --es cmd "$name" || say "broadcast failed: $args"
      fi
      ;;
    tap)
      if [ "$REAL_TAPS" = "1" ]; then
        x="${args%% *}"
        y="${args#* }"
        run pico-cli emulator input tap --source eye_hand --x "$x" --y "$y" --format json || say "tap failed: $args"
      else
        say "tap $args skipped (REAL_TAPS=0)"
      fi
      ;;
    still) run pico-cli capture screenshot --device "$DEVICE" --out "$OUT/$args.png" || say "still failed: $args" ;;
    caption | end) ;;
  esac
  printf '%s\t%s\t%s\t%s\n' "$t" "$AT" "$kind" "$args" >> "$OUT/shot-log.tsv"
  i=$((i + 1))
done

if [ -n "$REC_PID" ]; then
  say "waiting for the recorder to finish"
  wait "$REC_PID"
  say "recorder exit $?"
  if [ "$RECORDER" = "adb" ]; then
    sleep 2
    run adb -s "$DEVICE" pull /sdcard/demo-raw.mp4 "$OUT/demo-raw.mp4" || say "could not pull the recording"
  fi
fi
if [ -n "$AUD_PID" ]; then
  kill "$AUD_PID" 2> /dev/null || true
  wait "$AUD_PID" 2> /dev/null || true
  say "host audio recorder stopped"
fi

# ------------------------------------------------------------------------------------------- captions

SRT="$OUT/demo.srt"
: > "$SRT"
k=0
i=0
while [ "$i" -lt "$N" ]; do
  if [ "${SK[$i]}" = "caption" ] && [ "${SA[$i]}" != "-" ]; then
    start=$(awk -F'\t' -v r="$((i + 2))" 'NR == r { print $2 }' "$OUT/shot-log.tsv")
    stop="$LAST"
    j=$((i + 1))
    while [ "$j" -lt "$N" ]; do
      if [ "${SK[$j]}" = "caption" ] || [ "${SK[$j]}" = "end" ]; then
        stop=$(awk -F'\t' -v r="$((j + 2))" 'NR == r { print $2 }' "$OUT/shot-log.tsv")
        break
      fi
      j=$((j + 1))
    done
    k=$((k + 1))
    # Captions are placed on the video's own clock: shot time plus the recorder's lead.
    s=$(awk -v a="$start" -v d="$LEAD" 'BEGIN { print a + d }')
    e=$(awk -v a="$stop" -v d="$LEAD" 'BEGIN { print a + d - 0.2 }')
    printf '%d\n%s --> %s\n%s\n\n' "$k" "$(srt_time "$s")" "$(srt_time "$e")" "${SA[$i]}" >> "$SRT"
  fi
  i=$((i + 1))
done
say "captions: $k in $SRT"

# ------------------------------------------------------------------------------------------- assemble and check

if [ "$DRY_RUN" != "1" ] && command -v ffmpeg > /dev/null && [ -f "$OUT/demo-raw.mp4" ]; then
  FINAL="$OUT/demo-raw.mp4"
  if [ -n "$TA" ] && [ -s "$OUT/audio.wav" ]; then
    OFF=$(awk -v a="$TA" -v v="$T0" 'BEGIN { printf "%.3f", a - v }')
    if awk -v o="$OFF" 'BEGIN { exit !(o >= 0) }'; then
      ffmpeg -y -loglevel error -i "$OUT/demo-raw.mp4" -itsoffset "$OFF" -i "$OUT/audio.wav" \
        -map 0:v -map 1:a -c:v copy -c:a aac -b:a 192k "$OUT/demo.mp4" >> "$LOG" 2>&1 && FINAL="$OUT/demo.mp4"
    else
      ffmpeg -y -loglevel error -i "$OUT/demo-raw.mp4" -ss "${OFF#-}" -i "$OUT/audio.wav" \
        -map 0:v -map 1:a -c:v copy -c:a aac -b:a 192k "$OUT/demo.mp4" >> "$LOG" 2>&1 && FINAL="$OUT/demo.mp4"
    fi
    say "audio offset ${OFF}s; muxed: $FINAL"
  fi
  if [ "$BURN" = "1" ]; then
    ( cd "$OUT" && ffmpeg -y -loglevel error -i "$(basename "$FINAL")" -vf subtitles=demo.srt -c:a copy demo-captioned.mp4 ) >> "$LOG" 2>&1 \
      && say "captions burnt in: $OUT/demo-captioned.mp4" || say "could not burn captions (ffmpeg without libass?)"
  fi
  if command -v ffprobe > /dev/null; then
    DUR=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$FINAL" 2>/dev/null)
    say "length of $FINAL: ${DUR}s (must be under 180)"
  fi
fi

if [ "$DRY_RUN" != "1" ]; then
  adb -s "$DEVICE" logcat -d > "$OUT/logcat.txt" 2>&1 || true
  pico-cli app logcat --package "$PKG" --lines 200 --level E --device "$DEVICE" > "$OUT/errors.txt" 2>&1 || true
  say "app log: $OUT/logcat.txt; errors: $OUT/errors.txt"
  say "Watch the whole video before using it: the recorder's receipt does not prove every shot landed."
fi
say "done: $OUT"
exit 0
