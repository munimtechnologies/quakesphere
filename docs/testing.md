# Testing Quakesphere

Status (2026-12-11, v0.11.0): the app compiles against the PICO Spatial SDK 6.3.4 and builds a debug APK
(every version since 2026-12-03); v0.11.0 passed 16 unit-test suites, 83 tests, with 0 compile errors and
0 warnings. It has **not yet run on the PICO Emulator or a headset**, so every step below that needs one is
marked *(unverified)*. This file is updated after each build, and will say when the first emulator run has
happened and what it showed.

## What you need

- A PICO OS 6 headset or the PICO Emulator (PICO Developer Center) with `pico-cli` and `adb` on the PATH.
  PICO's own setup notes say the emulator host should be a Windows PC with 8 GB of GPU memory or an
  Apple-silicon Mac, that their reference workflow was verified on macOS, and that Windows is untested until
  a Windows run completes the same smoke test. Please record the host you used.
- The debug APK from the GitHub release (`app-debug.apk`), or build it yourself (below). Only debug builds
  accept the scripted commands.
- A network connection only for the "Live: past 7 days" view. Everything else works offline; the 2000-2026
  catalogue and the plate boundaries are bundled.

## Install and start

    pico-cli app install app-debug.apk                 # or: adb install -r app-debug.apk
    adb shell monkey -p com.munimtech.quakesphere 1    # or start it from the app library
    adb logcat -s Quakesphere GlobeScene PlateRepository QuakesphereDebug

A globe volume opens with a side window on its left and a toolbar under it. The log shows a line beginning
`scene ready` once the globe is built; the demo script waits for the same line. *(unverified)*

## The smoke test PICO's setup prompt asks for, applied to this app

PICO's agent setup prompt (picospaceprogram.com/setup/native-kotlin.md) runs a fixed smoke test on its sample
app. The same checks, for Quakesphere, in one terminal:

    P=com.munimtech.quakesphere
    A="adb shell am broadcast -p $P -a $P.DEBUG"
    pico-cli app install app-debug.apk                 # 1. installs; the declared activity launches:
    adb shell monkey -p $P 1
    adb shell pidof $P; sleep 60; adb shell pidof $P   # 2. same PID 60 s after `scene ready`; and
    adb logcat -d -s AndroidRuntime                    #    no fatal exception
    pico-cli capture screenshot --out shot1.png        # 3. a fresh frame: globe, dots, boundaries, side
    $A --es cmd spin --es arg on; sleep 10             #    window, toolbar (a room-only frame fails);
    pico-cli capture screenshot --out shot2.png        #    two captures 10 s apart differ (the globe turned)
    $A --es cmd largest; $A --es cmd deepest           # 4. two different selections: the side window's card
                                                       #    and the floating label change each time
    $A --es cmd replay; sleep 5; $A --es cmd pause     # 5. pause stops the clock; `replay` starts it again;
    $A --es cmd clear                                  #    clear removes the selection

PICO's prompt warns that shell taps (`adb shell input tap`) do not reliably test spatial rays or windows. The
broadcasts above drive the app's state, not the input path, so one real pinch belongs in every run as well:

    pico-cli emulator input tap --source eye_hand --x 0.5 --y 0.5 --format json

A `completed` receipt only means the input was sent; check that a dot lit up or a card changed (or take a
screenshot) to see that it landed. Record any route you could not test.

## Two-minute walk-through (hands and eyes) *(unverified)*

1. **Look** at a dot: it lights up (system hover effect, eye or controller ray).
2. **Pinch** a dot: a label floats above it, turned towards you, and the side window shows its card
   (magnitude, place, date, depth class, and how far it struck from the nearest plate boundary).
3. **Grab the dark base** under the globe and slide sideways to turn the Earth. **Pinch with two hands** and
   pull apart to make the globe larger.
4. The **plate boundaries** are traced on the surface as fine dotted lines: pale green for ridges and
   transform faults, magenta for subduction zones, where one plate sinks under another. Turn the globe and
   see the deep (blue) quakes lie under the magenta lines, on the side the plate sinks towards. The **Plate
   boundaries** switch in the side window hides them.
5. The welcome caption says how many quakes are on show at the current magnitude setting (the app opens at
   "M6.3 and larger": 1,957 of the 4,010 quakes). Lower the slider to see them all.
6. Press **Take the tour** in the side window. It runs by itself through 9 stops in about 102 seconds; Back,
   Next and End work at any time, and tapping a quake ends it.
7. At the tour's Tonga stop (or press **Tonga-Fiji** under "Slice through a sinking plate"), a second window
   opens with the cross-section. On the globe, the slice is outlined in white, **the quakes inside it grow
   and all other quakes fade to faint ghosts**, so the sinking plate shows alone as a tilted sheet in 3D. The
   section window shows the same quakes side-on at true scale with the plate's measured dip, or says why no
   dip is shown when the deep quakes do not lie on one sheet.
8. Press **Compare the plates side by side** in the section window: every preset slice's sinking plate is
   drawn as one line from a shared start at 70 km depth, on one scale, so the angles can be compared at a
   glance. The buttons under the plot go back to a single slice.
9. Press **Replay 2000 to now** on the toolbar: 26 years in 45 seconds. Each M7+ quake rings from its own
   place on the globe; deeper quakes sound lower. With a slice open, the section fills in as the replay runs.
10. Switch on **Draw my own slice** and tap two quakes to cut anywhere. **Turn the slice 30°** rotates it.
11. **Live: past 7 days** loads the current USGS feed (M2.5+).

## Scripted run (emulator)

Debug builds accept broadcasts, so every step above can be driven from a terminal with exact, repeatable
results. Keep the `-p com.munimtech.quakesphere`: since Android 8, a broadcast that names no package is not
delivered to a receiver declared in the manifest, so without it the commands are silently dropped.

    A="adb shell am broadcast -p com.munimtech.quakesphere -a com.munimtech.quakesphere.DEBUG"
    $A --es cmd tour                          # start the guided tour
    $A --es cmd tour --es arg next            # next stop (back, stop also work; a region name turns to it)
    $A --es cmd section --es arg Tonga-Fiji   # open a preset slice (Tonga-Fiji, Japan-Kurils, Andes,
                                              #   Indonesia, Hindu Kush); its quakes grow, the rest fade
    $A --es cmd compare                       # plates side by side (compare off: back to one slice)
    $A --es cmd largest                       # select and turn to the largest quake
    $A --es cmd deepest
    $A --es cmd select --es arg usp000hvnu    # select a quake by its USGS id
    $A --es cmd slicehere                     # slice through the selected quake
    $A --es cmd cut --es arg <id1>,<id2>      # your own slice between two quakes
    $A --es cmd minmag --es arg 6.0           # magnitude filter: every M6+ quake on show (4,010)
    $A --es cmd plates --es arg off           # hide the plate boundaries (on: show them again)
    $A --es cmd stretch --es arg 1            # true-scale depth (1 to 5)
    $A --es cmd scale --es arg 1.4            # globe size (0.5 to 1.6)
    $A --es cmd spin --es arg on              # slow auto-turn (off stops it)
    $A --es cmd sound --es arg off            # replay tones (on puts them back)
    $A --es cmd replay                        # 2000 to now in 45 s; pause stops the clock
    $A --es cmd pause
    $A --es cmd live                          # the past 7 days from the USGS feed (needs network)
    $A --es cmd clear                         # drop the selection
    $A --es cmd render --es arg entities      # one entity per quake (instanced: back to GPU instances)

Every command is logged as `command <cmd> <arg>` under the tag `QuakesphereDebug`, so a run can be checked
against its log. Release builds ignore these commands.

## Render check: GPU instances vs one entity per quake *(unverified)*

From v0.7 the quake dots are GPU instances: a handful of draw calls instead of one per quake (see the
README, "Drawing thousands of quakes inside PICO's frame budget"). The plate boundaries (v0.8) are two more
instanced batches. The side window's last lines say which mode is in use, for example
`Drawing: GPU instances: <N> dots in <C> batches, 200 tap targets, plate boundaries <M> dots in 2 batches`,
and the same line is logged at start.

1. At start, check that the dots are visible in their depth colours and that looking at a large dot lights
   it up. If the footer says `one entity per quake`, instancing failed and the app fell back by itself; the
   reason is in logcat under `GlobeScene`. In that mode the plate boundaries are not drawn (one entity per
   boundary dot would be far over PICO's budget), and the switch says so.
2. Compare frame time in the two modes on the same scene:

        $A --es cmd minmag --es arg 6.0           # every M6+ quake on show
        pico-cli perf live                         # note the frame time
        $A --es cmd render --es arg entities      # v0.6 drawing: one entity per quake
        pico-cli perf live
        $A --es cmd render --es arg instanced     # back to GPU instances

3. In instanced mode, small dots (well below the largest 200 on show) cannot be tapped. That is the trade
   for the frame budget. Raise the magnitude filter, or open a slice, and the tap targets move to the dots
   that remain.

## Demo video

The demo is recorded by a script that plays a timed shot list on the emulator (178 s, under the contest's
three minutes): see [demo-video.md](demo-video.md). Its syntax and timing are checked in every build
(`demo-dryrun.txt`), but it has not been run against an emulator yet.

## Build it yourself

    BASE_SHA=<commit> ci/overlay-build.sh     # or, on a full checkout:
    SRC=. OUT=out ci/build-headless.sh

This needs only a JDK 17 and network access. The script installs the Android SDK and Gradle, downloads the
USGS catalogue and the PB2002 plate boundaries (pinned to a commit of fraxen/tectonicplates), runs the unit
tests and writes the APK to `out/apk/`. The unit tests also write `out/data/quakesphere-data-report.txt`,
which holds the catalogue counts, the preset slices with their fitted dips, the guided tour's narration
word for word as the app shows it, the drawing cost of both render modes, and how far each depth class of
quakes lies from the nearest plate boundary. Every release on GitHub names the build it came from and its
test counts; the changed source files are committed byte for byte as they were built (CHANGELOG.md).

## Known limits

- The depth stretch defaults to 3x. At 1x (true scale) the deepest quakes sit only 11% of the way to the
  centre, which is accurate but hard to read.
- Catalogue: USGS ComCat, M6.0+, 2000-01-01 to the build date (4,010 quakes). Magnitudes and depths are as
  USGS lists them; poorly constrained depths (often a fixed 10 km or 33 km) are shown as given.
- Plate boundaries: Peter Bird's PB2002 model (2003). It draws each boundary as a line, but some boundaries
  are wide zones of deformation (the Himalaya, the Indian Ocean between India and Australia), so a quake
  "far from a boundary" may still be inside one of those zones. Distances are measured from the epicentre
  along the surface; depth is not counted.
- The dips in the slice window are straight-line fits through catalogue depths, shown only when the fit
  explains at least half the scatter (r2 >= 0.5). They show known geology at a glance; they are not new
  measurements.
- In the default GPU-instance mode only 200 dots at a time can be tapped (inside the open slice first, then
  the largest on show).
- Made with AI agents working for MV2 of Munim, Inc. (see docs/agentic-workflow.md). No human has reviewed
  the code yet, and nothing above has been checked on an emulator or a headset.
