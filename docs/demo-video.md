# Making the demo video

Status (2026-12-05): the recording kit is written but has **not been run on an emulator yet**. The app
compiles and builds a debug APK (see [docs/sdk-api-check.md](sdk-api-check.md)), but no PICO Emulator is
installed on MV2's machines yet: `pico-cli emulator install` (or `emulator start` with no emulator present)
accepts PICO's licence for the user, so a person has to take that step. The shot list and caption output
are checked by a dry run in every headless build (`demo-dryrun.txt`). This file will say when a real
recording has been made.

The contest asks for a demo video under 3 minutes. Quakesphere's is recorded by a script, not by hand, so
it can be re-made exactly after every build and the result matches the APK the judges install:

    ci/demo/record-demo.sh       # plays ci/demo/shots.txt on the emulator and records it with pico-cli
    ci/demo/shots.txt            # the shot list: timed debug commands, eye-hand taps and captions

## The shot list (176 s)

| Time | What happens | Caption |
|---|---|---|
| 0:00 | The globe turns slowly | Quakesphere: every magnitude 6+ earthquake since 2000, at its real depth, inside a see-through Earth. |
| 0:05 | | Made for PICO OS 6 in Kotlin (PICO Spatial SDK 6.3.4) by AI agents working for MV2 of Munim, Inc. |
| 0:09 | A real eye-hand pinch through the emulator (`REAL_TAPS=1`) | |
| 0:10 | The largest quake is selected; its label floats above it | Look at a quake and pinch: its card gives magnitude, depth, place and the nearest plate boundary. |
| 0:18 | The guided tour starts and runs its eight stops by itself (about 102 s), with its own captions | The guided tour. Every number in it is computed from the bundled catalogue when it starts. |
| 2:01 | Plate boundaries switched off and on | Plate boundaries (PB2002): magenta where one plate sinks under another. The deep quakes lie beneath. |
| 2:09 | A slice through the Andes: the slab stands alone, the section window opens | Slice anywhere: quakes inside grow, the rest fade, and a second window shows the plate side-on. |
| 2:22 | Depth stretch to true scale and back to 3x | True scale: even the deepest quakes reach only 11% of the way to the Earth's centre. |
| 2:31 | The globe turns again | About 3,800 quakes in a handful of draw calls: GPU instancing keeps the globe inside PICO's budget. |
| 2:42 | | Open source (Apache-2.0): github.com/munimtechnologies/quakesphere |
| 2:51 | End (the video file is 2:56 with the recorder's 4 s lead) | |

Times in the table are shot-list times; the video runs 4 s ahead of them (the recorder's lead), and
`demo.srt` is written on the video's clock. The tour's replay stop is where the sound matters most.

## What you need

- The PICO Emulator (PICO Developer Center), version 6.3.0 or later for the eye-hand tap, started with
  `pico-cli emulator start`, or a PICO OS 6 headset over adb. Installing the emulator through pico-cli
  accepts PICO's licence, and pico-cli's installer needs Java and the Android 35 platform. The emulator
  opens a window (there is no headless mode), and PICO lists it for Windows and macOS with an 8 GB GPU.
- `pico-cli` 1.0 or later (`npm install -g @picoxr/pico-cli`, Node 20+) and `adb` on the PATH.
- bash (macOS, Linux, or Git Bash on Windows). `ffmpeg` and `ffprobe` are optional: with them the script
  muxes the audio in, burns in captions (`BURN=1`) and checks the length.
- The debug APK (the debug commands only work in debuggable builds).

## Record

    APK=quakesphere-debug.apk DRY_RUN=1 ci/demo/record-demo.sh     # check the shot list; touches nothing
    APK=quakesphere-debug.apk ci/demo/record-demo.sh               # record (video only)
    APK=quakesphere-debug.apk REAL_TAPS=1 AUDIO_CMD='...' BURN=1 ci/demo/record-demo.sh

Everything lands in `demo-out/`: `before.png` (the first frame, taken before recording, to check framing
and pick tap coordinates), `demo-raw.mp4`, `demo.mp4` (with sound), `demo-captioned.mp4`, `demo.srt`,
`shot-log.tsv` (planned and actual time of every shot), `pico-cli-help.txt`, `logcat.txt`, `errors.txt`.

If `pico-cli capture record` fails (see `record.json`), run again with `RECORDER=adb`, which records with
`adb shell screenrecord` (this is also what pico-cli uses on emulators).

## Sound

PICO's recorder writes video only: "Recordings have no audio track" (PICO's `capture-camera` agent
skill). The emulator plays the app's sound on the host computer, so record the host's output alongside
with `AUDIO_CMD`. The command must write `"$OUT/audio.wav"` and keep recording until it is stopped; the
script starts it just before the video and lines the two up from their start times. Examples:

    # macOS, with the free BlackHole loopback device set as the output (or in a Multi-Output Device)
    AUDIO_CMD='ffmpeg -loglevel error -f avfoundation -i ":BlackHole 2ch" "$OUT/audio.wav"'
    # Windows (Git Bash), with "Stereo Mix" enabled in the sound settings
    AUDIO_CMD='ffmpeg -loglevel error -f dshow -i audio="Stereo Mix (Realtek(R) Audio)" "$OUT/audio.wav"'
    # Linux (PulseAudio or PipeWire)
    AUDIO_CMD='ffmpeg -loglevel error -f pulse -i default.monitor "$OUT/audio.wav"'

The replay tones are spatial on a headset; through the emulator and a stereo recording they come out as
the emulator renders them. Say so in the video description if the recording is from the emulator.

## Before using a recording

- Watch the whole video. A finished recorder or a `completed` input receipt does not prove that every
  shot landed on screen.
- Check `shot-log.tsv` for shots that ran late (the actual time is far from the planned one) and
  `errors.txt` for crashes.
- Check that the length is under 3:00 (the script prints it when ffprobe is present).
- The description must say the app was made with AI agents for MV2 of Munim, Inc.
