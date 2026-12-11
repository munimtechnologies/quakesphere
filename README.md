# Quakesphere

A PICO OS 6 spatial app (Kotlin, PICO Spatial SDK 6.3.4) that puts every magnitude 6+ earthquake since
2000 inside a see-through Earth on your desk, each at its real depth, with the tectonic plate boundaries
traced on the surface. Seen in 3D, the deep quakes no longer look like scattered dots. They line up into
tilted sheets under the magenta subduction lines: the plates sinking under Japan, Tonga, the Andes and
Indonesia, down to the 660 km boundary where earthquakes stop. Slice through any of them: the quakes in
the slice grow on the globe while every other quake fades to a ghost, and a second window shows the sinking
plate side-on, at true scale, with its measured dip. Replay 26 years in 45 seconds and every great quake
rings from the spot where it struck, lower the deeper it was.

Status: **v0.11.0, work in progress.** All SDK calls were checked against PICO's API reference (6.2.8 and
6.3.4), PICO's Apache-2.0 sample apps and PICO's own agent guidelines (PICO-Intelligent-Plugins). Every
version since 2026-12-03 compiles against the SDK and builds a debug APK on Linux (a sealed build box, or
MV2's own Ubuntu machine), with its unit tests passing (v0.11.0: 16 suites, 83 tests); each GitHub release
names the build it came from, and [CHANGELOG.md](CHANGELOG.md) says how each version was built. The app
has **not yet run on the PICO Emulator or a headset**. This README will say when it has. Testing
instructions for judges: [docs/testing.md](docs/testing.md). The demo video will be recorded by a script
([docs/demo-video.md](docs/demo-video.md)).

## What it does

- **A guided tour** (9 stops, about 100 seconds; "Take the tour" in the side window or "Tour" on the
  toolbar). It walks through the catalogue's own story. First the welcome, which says how many quakes are
  on show at the current magnitude setting, then how many are shallow and how many deep. Next come the
  largest quakes, with their energy compared to a magnitude 7, and a slice through the sinking plate under
  Tonga with its measured dip. After that, the deepest quake, the quake farthest from any plate edge (a
  magnitude 6.7 under Hawaii, 3,528 km from the nearest boundary), then Japan and its biggest quake, and
  finally the replay with sound. Every number in a caption is computed from the bundled catalogue when the
  tour starts, so it stays true if the data changes. Back, Next and End buttons; tapping a quake ends the
  tour.
- **A volume, not a window.** The globe is a wireframe Earth in a volumetric WindowContainer. Each
  earthquake is a glowing dot at its latitude, longitude and depth. Colour shows the depth class
  (shallow <70 km, intermediate 70-300 km, deep 300-700 km) and size shows magnitude.
- **Plate boundaries.** Peter Bird's PB2002 model (52 plates) is traced on the surface as fine dotted
  lines: pale green for ridges and transform faults, magenta for subduction zones, where one plate sinks
  under another. With both on the globe you can see why the deep quakes are where they are: under the
  magenta lines, on the side the plate sinks towards. A quake's card says how far it struck from the
  nearest boundary and which two plates meet there. A switch hides the lines.
- **Depth stretch.** At true scale even the deepest quakes sit only 11% of the way to the centre, so a
  slider stretches depth up to 5x to make the slabs readable. A faint inner shell marks 660 km.
- **Hands and eyes.** Look at a dot and it lights up (system hover effect). Tap it, and a small label
  floats above it, turned towards you, with its magnitude, depth, place and date. Grab the pedestal and
  slide to turn the Earth. Pinch with two hands to resize the globe.
- **Cross-section window** (a second WindowContainer). Pick a sinking plate (Tonga-Fiji, Japan-Kurils,
  Andes, Indonesia, Hindu Kush), slice through the quake you selected, or switch on "Draw my own slice"
  and tap two quakes. The cut is outlined on the globe, **the quakes inside it are drawn 1.8x larger and
  every quake outside it fades to 14% opacity**, so the slab stands alone in 3D from any angle, with the
  rest of the world still faintly there for context. The section window plots every quake within 150 km
  of the line by distance and depth on **one shared scale**, so the angle you see is the real angle. It
  fits a line through the quakes deeper than 70 km and reports the plate's average dip and direction (for
  example "towards the west"), but only when the fit explains at least half the scatter; under the Hindu
  Kush, where the deep quakes do not lie on one sheet, it says so instead. Selecting a quake on the globe
  rings it in the section. During a replay the section fills in with time, so you watch the plate's
  outline appear quake by quake.
- **Sinking plates side by side.** One button in the section window draws every preset slice's plate as
  a single line from a shared start at 70 km depth, on one scale, so the dips can be compared at a glance:
  about 68 degrees under Indonesia, 43 under Tonga, 37 under the Andes, 24 under Japan.
- **Spatial sound.** During the replay each M7+ quake plays a short tone from its own position on the
  globe. Pitch falls with depth (eight steps over two and a half octaves, 0 to 700 km), so a burst of
  deep quakes under Tonga sounds different from a shallow sequence off Japan. The tones are synthesised
  in the app; there are no audio files.
- **Side window** (Subwindow): the tour, the selected quake, filters, slices, depth stretch, plate
  boundaries, spin and sound.
- **Toolbar**: replay 2000 to now in 45 seconds, a **live** view of the past 7 days of M2.5+ quakes from
  the public USGS feed, and the tour.
- **Works offline.** The 2000-2026 catalogue and the plate boundaries are bundled with the app. Only the
  live view needs a network.

## Drawing thousands of quakes inside PICO's frame budget

PICO's guideline for shared-space apps (the `spatial-sdk-guideline` skill in
[PICO-Intelligent-Plugins](https://github.com/Pico-Developer/PICO-Intelligent-Plugins), reference
`performance-budgets.md`) budgets about **30 active entities and 80 draw calls per frame** at 90 fps. Up to
v0.6 Quakesphere drew each of its ~4,000 quakes as its own entity, with its own collider and hover effect:
thousands of draw calls, far over that budget. From v0.7 the dots are **GPU instances**
(`ModelComponent.meshInstances` with a `MeshInstancesResource`): one batch per depth colour and look
(normal or faded), plus one for the slice outline, so the whole globe takes a handful of draw calls. The
plate boundaries (v0.8), a few thousand dots spaced 0.75° apart, are two more batches. Taps and gaze still
work through a pool of 200 invisible tap targets. Every few hundred milliseconds they move to the dots on
show: those inside the open slice first, then the largest. If instancing fails at runtime, the app falls
back to one entity per quake by itself and leaves the boundaries out. The side window's footer says which
mode is in use, and the `render` debug command switches between the two so frame time can be compared
with `pico-cli perf`. The data report prints the cost of both modes for the real catalogue.

## Build (headless, no Android Studio)

    ci/build-headless.sh        # SRC=<repo> OUT=<dir>: installs SDK + Gradle 8.10.2, fetches the
                                # USGS catalogue and the PB2002 boundaries into app/src/main/assets,
                                # runs unit tests, builds the APK
    ci/overlay-build.sh         # BASE_SHA=<commit> OVERLAY=<dir>: the same, on this repo at a commit
                                # plus a folder of changed files (see docs/agentic-workflow.md); in a
                                # container under 2.9 GB it shrinks Gradle's heap to 1152 MB, 1 worker;
                                # also dry-runs the demo-video kit (demo-dryrun.txt); at the end it stops
                                # only the Gradle daemons it started itself

There is no GitHub Actions workflow: builds run in MV2's own sealed Linux build boxes and on his Ubuntu
machine, and each release names the build it came from. Or build with a local Android SDK and Gradle
8.10.2+: `gradle :app:testDebugUnitTest :app:assembleDebug`.
The PICO Spatial SDK resolves from PICO's public Maven repository
(`https://artifact.bytedance.com/repository/Volcengine`). Toolchain versions match PICO's SpatialUI
sample (AGP 8.8.2, Kotlin 2.0.0, SDK BOM 6.3.4). `-PspatialBom=6.2.8` builds against the previous SDK.

Unit tests (JVM, no device): CSV parsing, globe geometry, quaternions, region angles, depth classes, label
placement, the cross-section maths (great-circle projection, date-line crossing, slice selection and the
globe highlight mask, dip fitting and the sheet rule), the plates-side-by-side view, the magnitude filter
(every slider step against the real catalogue), the replay sound (depth bands, pitch steps, WAV encoding,
which quakes ring each frame), the guided tour (every caption checked against a hand-made catalogue whose
numbers are worked out by hand, plus the player's clock and the far-from-any-boundary search), the render
plan (instance batches, which dots get tap targets, draw-call budget), and the plate boundaries (GeoJSON
reading, even dot spacing along a line, distance from a point to a great-circle arc, the nearest boundary
across the date line, plate names). When the real catalogue is present, `CatalogReportTest` writes
`app/build/quakesphere-data-report.txt`: counts, the largest and deepest quakes, what each preset slice
holds, the tour exactly as narrated, the drawing cost of both render modes, and how far each depth class of
quakes lies from the nearest plate boundary, with the quakes farthest from any boundary.

## Test on the PICO Emulator

Step-by-step instructions for judges, with PICO's own smoke test applied to this app and a two-minute
hands-and-eyes walk-through, are in [docs/testing.md](docs/testing.md). In short:

    pico-cli app install app/build/outputs/apk/debug/app-debug.apk
    adb shell am broadcast -p com.munimtech.quakesphere -a com.munimtech.quakesphere.DEBUG --es cmd tour
    adb shell am broadcast -p com.munimtech.quakesphere -a com.munimtech.quakesphere.DEBUG --es cmd tour --es arg next
    adb shell am broadcast -p com.munimtech.quakesphere -a com.munimtech.quakesphere.DEBUG --es cmd section --es arg Tonga-Fiji

Keep the `-p com.munimtech.quakesphere`: since Android 8 a broadcast without a package is not delivered to
a receiver declared in the manifest. For exact, repeatable control (tests and the demo recording), debug
builds accept these commands: `tour` (guided tour; `--es arg next|back|stop`, or a region name such as
`Andes` to turn to it), `select <usgs-id>`, `largest`, `deepest`, `section <name>`, `compare [off]`,
`slicehere`, `cut <id1>,<id2>`, `scale <0.5-1.6>`, `replay`, `pause`, `live`, `minmag <m>`,
`stretch <1-5>`, `spin on|off`, `sound on|off`, `plates on|off`, `clear`, `render entities|instanced`.
Release builds ignore them. PICO Emulator 6.3.0 and later can also send real eye-hand input
(`pico-cli emulator input tap --source eye_hand --x 0.5 --y 0.5`); the demo recording uses it for one pinch.

## Demo video

`ci/demo/record-demo.sh` installs the APK, launches it, waits for the app's "scene ready" log line and
records a 178-second demo with `pico-cli capture record` while it plays the timed shot list in
`ci/demo/shots.txt` (debug commands, eye-hand taps and captions). It writes the caption file (`demo.srt`)
from the actual shot times, a log of when each shot ran, and, because PICO's recorder has no audio track,
muxes in host audio when given a recorder command. Details and examples: [docs/demo-video.md](docs/demo-video.md).

## How it was made

Quakesphere is made with AI agents (Claude) working for MV2 of Munim, Inc. An agent read PICO's public
API reference, Apache-2.0 samples and agent guidelines, wrote the code and unit tests, and builds the APK
in a sealed Linux container (or on MV2's own Ubuntu machine when the shared build queue is full). Each
iteration reads the compiler output and a `javap` dump of the SDK's real API and fixes the code; the
built source files are committed byte for byte, checked by SHA-256. No human has written or reviewed the
code yet. The full process, including its limits, is in [docs/agentic-workflow.md](docs/agentic-workflow.md).
The draft contest write-up is in [docs/devpost.md](docs/devpost.md).

## Changelog

From v0.9.0 the changelog, with how each version was built and tested, is in [CHANGELOG.md](CHANGELOG.md).

- **0.11.0** (2026-12-08): every quake the magnitude filter names is shown (the default "M6.3 and larger"
  had hidden the 427 quakes of exactly M6.3, a single-precision rounding); the tour's welcome says how many
  quakes are on show; APK version 0.11.0.
- **0.10.0** (2026-12-07): sinking plates side by side in the section window; `compare` debug command.
- **0.9.0** (2026-12-07): Indonesia and Japan-Kurils slices re-aimed to where the catalogue holds a
  sinking plate; no dip shown for a weak fit; a ninth tour stop, "Far from any plate edge".
- **docs** (2026-12-05): the build story corrected: no GitHub Actions build exists; builds run in sealed
  Linux boxes and on MV2's own machine, and the app compiles and builds an APK since 2026-12-03.
- **docs** (2026-12-03): scripted demo-video kit (`ci/demo/record-demo.sh`, `ci/demo/shots.txt`,
  docs/demo-video.md) following PICO's own agent skills for deploying, recording and eye-hand input; the
  overlay build dry-runs it; draft Devpost write-up (docs/devpost.md); the README no longer says the
  emulator cannot script hand input (PICO Emulator 6.3.0+ can).
- **0.8.0** (2026-12-03): tectonic plate boundaries (PB2002, Bird 2003) traced on the globe as two GPU
  instance batches, pale green for ridges and transforms and magenta for subduction zones, with a side-window
  switch and a `plates` debug command; each quake's card says how far it struck from the nearest boundary
  and which plates meet there; the build fetches the boundaries pinned to a commit; plate unit tests and a
  boundary-distance section in the data report; version 0.8.0.
- **0.7.0** (2026-12-02): quake dots are drawn as GPU instances (`MeshInstancesResource`), one batch per
  depth colour and look plus one for the slice outline, instead of one entity per quake. This brings the
  globe from thousands of draw calls to a handful, within PICO's shared-space guideline of about 80. A pool
  of 200 invisible tap targets follows the dots on show (inside the slice first, then the largest). The app
  falls back to one entity per quake by itself if instancing fails. New `render` debug command, a render
  line in the side window, render-plan unit tests, and drawing cost in the data report; version 0.7.0.
- **0.6.0** (2026-12-02): with a slice open, every quake outside it fades to a faint ghost (same depth
  colour, 14% opacity) by swapping the marker's material in place (`ModelComponent.materials[0]`); if the
  swap is not supported the app falls back to the 0.5 look. Overlay builds fit Gradle to small CI
  containers; the unit-test JVM is capped at 384 MB; version 0.6.0.
- **0.5.0** (2026-12-02): the quakes inside an open slice are drawn 1.8x larger on the globe (preset
  slices, your own cuts and the tour's slice stops), with a unit-tested selection mask shared with the
  section plot; testing instructions for judges (docs/testing.md); debug broadcasts now name the package
  (`-p`), without which Android 8+ drops them; version 0.5.0.
- **0.4.0** (2026-12-02): guided tour built from the catalogue's own numbers (8 stops, about 100 s), with
  a caption card, progress bar and Back/Next/End; `tour` debug command drives it; a catalogue report
  test that prints the tour narration; overlay builds (`ci/overlay-build.sh`); agentic-workflow notes.
- **0.3.0** (2026-12-02): moved to PICO Spatial SDK 6.3.4 (released 2026-12-02); floating label on the
  selected quake (AttachmentPanel + LookAt); depth-pitched spatial sound in the replay
  (ObjectAudioComponent, synthesised WAV tones); the cross-section fills in during the replay; app icon;
  `resizetype` set for the volume; unused tracking module dropped.
- **0.2.0** (2026-11-29): cross-section window, gaze highlight, two-hand scale, see-through shell fix.
- **0.1.0** (2026-11-26): globe volume, depth stretch, quake cards, replay, live feed.

## Data and licences

- Code: Apache-2.0 (see LICENSE). Copyright 2026 Munim, Inc.
- Earthquake data: [USGS ANSS ComCat](https://earthquake.usgs.gov/earthquakes/search/) and the
  [USGS real-time feeds](https://earthquake.usgs.gov/earthquakes/feed/v1.0/csv.php), public domain
  (U.S. Government work).
- Plate boundaries: P. Bird (2003), An updated digital model of plate boundaries, *Geochemistry,
  Geophysics, Geosystems* 4(3), 1027, doi:10.1029/2001GC000252. GeoJSON from
  [fraxen/tectonicplates](https://github.com/fraxen/tectonicplates) (commit 339b0c5), Open Data Commons
  Attribution License v1.0; credit Hugo Ahlenius, Nordpil and Peter Bird. Fetched at build time, not stored
  in this repo.
- PICO Spatial SDK: PICO's own terms. It is fetched at build time and not redistributed here.

Contact: MV2, Munim, Inc., mv2@munimtech.com
