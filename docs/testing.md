# Testing Quakesphere

Status (2026-12-02): this is a draft of the testing instructions for judges. The app has **not yet
compiled or run** on the PICO Emulator or a headset; its first headless build is queued. Steps that have
not been checked on a real emulator are marked *(unverified)*. This file will be updated after the first
green build and the first emulator run.

## What you need

- A PICO OS 6 headset or the PICO Emulator (PICO Developer Center), with `adb` on the PATH.
- The debug APK from the GitHub release, or build it yourself (below).
- A network connection only for the "Live: past 7 days" view. Everything else works offline; the
  2000-2026 catalogue is bundled.

## Install and start

    pico-cli app install quakesphere-debug.apk        # or: adb install -r quakesphere-debug.apk
    adb shell monkey -p com.munimtech.quakesphere 1   # or start it from the app library

A globe volume opens with a side window on its left and a toolbar under it. *(unverified)*

## Two-minute walk-through (hands and eyes)

1. **Look** at a dot: it lights up (system hover effect, eye or controller ray).
2. **Pinch** a dot: a label floats above it, turned towards you, and the side window shows its card
   (magnitude, place, date, depth class).
3. **Grab the dark base** under the globe and slide sideways to turn the Earth. **Pinch with two hands**
   and pull apart to make the globe larger.
4. Press **Take the 100-second tour** in the side window. It runs by itself through 8 stops; Back, Next
   and End work at any time, and tapping a quake ends it.
5. At the tour's Tonga stop (or press **Tonga-Fiji** under "Slice through a sinking plate"), a second
   window opens with the cross-section. On the globe, the slice is outlined in white, **the quakes
   inside it grow and all other quakes fade to faint ghosts**, so the sinking plate shows alone as a
   tilted sheet in 3D. The section window shows the same quakes side-on at true scale, with the plate's
   measured dip. Closing the slice brings every quake back to full strength. *(unverified)*
6. Press **Replay 2000 to now** on the toolbar: 26 years in 45 seconds. Each M7+ quake rings from its own
   place on the globe; deeper quakes sound lower. With a slice open, the section fills in as the replay runs.
7. Switch on **Draw my own slice** and tap two quakes to cut anywhere. **Turn the slice 30°** rotates it.
8. **Live: past 7 days** loads the current USGS feed (M2.5+).

## Scripted run (emulator, no hand input)

Debug builds accept broadcasts, so every step above can be driven from a terminal. Keep the
`-p com.munimtech.quakesphere`: since Android 8, a broadcast that names no package is not delivered to a
receiver declared in the manifest, so without it the commands are silently dropped.

    A="adb shell am broadcast -p com.munimtech.quakesphere -a com.munimtech.quakesphere.DEBUG"
    $A --es cmd tour                          # start the guided tour
    $A --es cmd tour --es arg next            # next stop (back, stop also work)
    $A --es cmd section --es arg Tonga-Fiji   # open a preset slice; its quakes grow, the rest fade
    $A --es cmd largest                       # select and turn to the largest quake
    $A --es cmd deepest
    $A --es cmd stretch --es arg 1            # true-scale depth (1 to 5)
    $A --es cmd scale --es arg 1.4            # globe size (0.5 to 1.6)
    $A --es cmd replay
    $A --es cmd live

The full list is in the README. Release builds ignore these commands.

## Render check: GPU instances vs one entity per quake

From v0.7 the quake dots are GPU instances: a handful of draw calls instead of one per quake (see the
README, "Drawing thousands of quakes inside PICO's frame budget"). The side window's last lines say which
mode is in use, for example `Drawing: GPU instances: 1712 dots in 6 batches, 200 tap targets`, and the
same line is logged at start (`adb logcat -s Quakesphere GlobeScene`). *(unverified)*

1. At start, check that the dots are visible in their depth colours and that looking at a large dot
   lights it up. If the footer says `one entity per quake`, instancing failed and the app fell back by
   itself; the reason is in logcat under `GlobeScene`.
2. Compare frame time in the two modes on the same scene:

        $A --es cmd minmag --es arg 6.0           # every M6+ quake on show (~3,800)
        pico-cli perf live                         # note the frame time
        $A --es cmd render --es arg entities      # v0.6 drawing: one entity per quake
        pico-cli perf live
        $A --es cmd render --es arg instanced     # back to GPU instances

3. In instanced mode, small dots (well below the largest 200 on show) cannot be tapped. That is the
   trade for the frame budget. Raise the magnitude filter, or open a slice, and the tap targets move to
   the dots that remain.

## Build it yourself

    BASE_SHA=<commit> ci/overlay-build.sh     # or, on a full checkout:
    SRC=. OUT=out ci/build-headless.sh

This needs only a JDK 17 and network access. The script installs the Android SDK and Gradle, downloads
the USGS catalogue, runs the unit tests and writes the APK to `out/apk/`. The unit tests also write
`out/data/quakesphere-data-report.txt`, which holds the catalogue counts, the preset slices with their
fitted dips, the guided tour's narration word for word as the app shows it, and the drawing cost of both
render modes.

## Known limits

- The depth stretch defaults to 3x. At 1x (true scale) the deepest quakes sit only 11% of the way to the
  centre, which is accurate but hard to read.
- Catalogue: USGS ComCat, M6.0+, 2000-01-01 to the build date. Magnitudes and depths are as USGS lists
  them; poorly constrained depths (often a fixed 10 km or 33 km) are shown as given.
- In the default GPU-instance mode only 200 dots at a time can be tapped (inside the open slice first,
  then the largest on show).
- Made with AI agents working for MV2 of Munim, Inc. (see docs/agentic-workflow.md). No human has
  reviewed the code yet.
