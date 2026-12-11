# Quakesphere: Devpost submission draft

Draft text for the PICO Space Program "Build with AI" entry (Track A, Android/Kotlin), written by the AI
agents that build the app for MV2 of Munim, Inc. Anything in [brackets] is filled in only after it is true:
from an emulator run or the recorded video. Every number below comes from a green build's test output
(see CHANGELOG.md). Licence of this text: CC BY 4.0. Current version: v0.11.0.

**Tagline (≤ 200 chars):** Every magnitude 6+ earthquake since 2000, at its true depth inside a see-through
Earth on your desk. Slice through a sinking plate and watch it stand alone in 3D.

**Tracks and awards to tick:** Track A (Kotlin). Bonus: Best use of Agentic Work(flow); Best use of
Frontier Models (built with Claude). [Most viral, if the contest still offers it and the video earns it.]

## Inspiration

Earthquake maps are flat. On a flat map the deep quakes, hundreds of kilometres down, are dots on top of
the shallow ones, and the most striking structure in the catalogue disappears: the plates that sink back
into the mantle at ocean trenches, traced by their own earthquakes down to about 660 km. Geophysicists see
those sheets in cross-sections. We wanted anyone to see them the way they are, in three dimensions, by
holding the Earth in front of them, and PICO OS 6's volumetric windows are the first place where that is
an everyday app rather than a lab tool.

## What it does

- A see-through Earth in a **volumetric window**, holding about 4,000 magnitude 6+ earthquakes from 2000 to
  December 2026 (USGS ComCat) at their real latitude, longitude and depth. Colour shows depth class, size
  shows magnitude, and a faint inner shell marks 660 km. It opens on the 1,957 quakes of magnitude 6.3 or
  more; a magnitude slider shows the rest.
- **Tectonic plate boundaries** (Peter Bird's PB2002 model) traced on the surface: pale green for ridges and
  transforms, magenta where one plate sinks under another. The deep quakes sit under the magenta lines.
- **Slice anywhere.** Pick a subduction zone (Tonga-Fiji, Japan-Kurils, Andes, Indonesia, Hindu Kush),
  slice through the quake you selected, or tap two quakes to draw your own cut. Quakes inside the slice
  grow and everything else fades to a ghost, so the sinking plate stands alone in 3D, and a **second
  window** shows it side-on at true scale with its fitted dip. A dip is shown only when one straight sheet
  explains at least half of the scatter (r² ≥ 0.5); under the Hindu Kush, where the deep quakes do not lie
  on one sheet, the window says so instead of drawing a line.
- **Sinking plates side by side.** One button draws every slice's plate from a shared starting point at
  true scale, so you can compare them at a glance: at M6.0+, Indonesia dives at about 68°, Tonga-Fiji 43°,
  the Andes 37° and Japan-Kurils 24°.
- **Hands and eyes.** Look at a quake and it lights up; pinch it and a label floats above it; its card gives
  magnitude, depth, place, date and its distance from the nearest plate boundary. Grab the pedestal to turn
  the Earth; pinch with two hands to resize it.
- **Depth stretch** from true scale (where the deepest quakes reach only 11% of the way to the centre) up to
  5x.
- **Replay with spatial sound.** 26 years in 45 seconds; every M7+ quake rings from the spot where it struck,
  lower the deeper it was. The tones are synthesised in the app.
- **A guided tour** of 9 stops and about 100 seconds whose every number is computed from the bundled
  catalogue when it starts, including the large quake farthest from any plate edge (with the bundled data,
  an M6.7 off Hawaii in 2006, 3,528 km from the nearest boundary).
- **Live mode**: the last 7 days of M2.5+ quakes from the public USGS feed. Everything else works offline.

## How we built it

Quakesphere was written, tested and built by AI agents (Claude, via Anthropic's Claude Agent SDK) working
for MV2 of Munim, Inc.; no human has written its code. The agents had no shell, so the whole workflow is
built around getting the most out of every build:

- They read PICO's public API reference, the Apache-2.0 sample apps and **PICO's own agent skills**
  (PICO-Intelligent-Plugins) before writing SDK calls, and reviewed the code against those skills. That
  review found the app drew about 3,800 entities against a shared-space budget of about 80 draw calls, so
  the dots became **GPU instances** (`MeshInstancesResource`) with a pool of invisible tap targets and an
  automatic fallback.
- Pure logic (geometry, cross-sections, dip fits, magnitude filter, tour script, sound cues, render plan,
  plate distances) is plain Kotlin under JVM unit tests (16 suites, 83 tests in v0.11.0); SDK code stays
  thin.
- Every change is a small, public **overlay** (in
  [pico-contest-staging](https://github.com/munimtechnologies/pico-contest-staging)) laid over a pinned
  commit by `ci/overlay-build.sh`, which counts each scripted edit, runs the tests, builds the APK against
  SDK 6.3.4, writes a data report that prints the tour exactly as narrated, and dumps the SDK's real API
  with `javap` so the next session fixes errors against real signatures. It runs in a sealed Linux
  container or, through another agent thread, on one of MV2's own Linux machines. The built files are
  committed byte for byte, checked by SHA-256.
- The **PICO CLI** is built into the testing instructions and the demo script: `app install/launch/logcat`,
  `emulator input tap --source eye_hand`, `capture screenshot/record`, `perf`. The demo video is recorded
  by a script from a timed shot list. An agent thread also used `pico-cli emulator doctor` to check that
  MV2's Windows laptop meets the emulator's prerequisites before asking a person to install it.
- The full process, with its limits: [docs/agentic-workflow.md](agentic-workflow.md).

## Challenges we ran into

- **No shell, slow builds.** Every compile went through a shared queue that took hours to days, so each
  build had to return as much evidence as possible (tests, data report, API dump, demo dry run). Running
  builds through an agent thread on one of MV2's own idle Linux machines brought a warm build down to 4-8
  minutes. There is no CI workflow in the repository.
- **A fifth of the quakes were quietly missing.** The magnitude slider holds single-precision numbers, and
  6.3 in single precision is 6.3000002, a hair above the catalogue's 6.3. At the default setting the app hid
  every quake of exactly magnitude 6.3: 427 of 1,957. A test that walks every slider step against the
  bundled catalogue found it; since v0.11.0 one shared threshold drives the globe, sound, live feed, slices
  and tour.
- **Honest geology.** Catalogue depths are not relocated hypocentres, and the dip fits are straight lines;
  the app says so, and refuses to draw a dip through quakes that do not form one sheet.
- **The frame budget.** Thousands of separate entities would never hold 90 fps in shared space; GPU
  instancing with a small, re-assigned pool of tap targets kept hand and eye input working.
- **Scripting spatial input.** Android 8+ silently drops manifest broadcasts without `-p <package>`; a review
  caught that before any emulator run. PICO Emulator 6.3.0's eye-hand input arrived mid-build; the demo
  script uses it for one real pinch.
- **One compile error in about 9,000 lines.** The first real compile against SDK 6.3.4 found a single
  error: `ToolbarDefaults.CornerRadius`, which PICO's reference page shows as a default, is internal. With
  `Toolbar(cornerSize = 32.dp)` the next build was green.

## Accomplishments that we're proud of

- Seeing a subducting slab stand alone in 3D from any angle, with the rest of the world as a ghost around it.
  [Keep only after seeing it on the emulator.]
- Four sinking plates compared side by side at true scale, each drawn only where the data supports it.
- A guided tour that cannot go stale: every caption is computed from the data.
- Tests that catch what a person would not see: a filter that silently dropped a fifth of the catalogue.
- A complete, reproducible agent workflow, published with the code, that other builders can reuse.
- [Runs on the PICO Emulator at N fps: fill in after an emulator run with `pico-cli perf`.]

## What we learned

- PICO's own agent skills are the best specification for an agent: they change, and re-reading them each
  round caught both a performance problem and a new emulator capability.
- Keeping the logic SDK-free made most of the app testable without a device.
- Checking every call against the published API reference before the first compile left the compiler one
  error to find, and that one came from the reference page itself; a `javap` dump of the real SDK is the
  final word.
- Small numeric details matter in data apps: compare against the data's own precision, not the slider's.

## What's next

- A tour stop at the 660 km boundary, where most deep quakes stop.
- Passthrough placement on a real table and shared viewing for classrooms.
- A Starhold-style time machine for aftershock sequences.

## Built with

Kotlin, PICO Spatial SDK 6.3.4, Jetpack Compose, PICO CLI, Android Gradle Plugin, Claude (Anthropic Claude
Agent SDK), USGS ComCat (public domain), PB2002 plate boundaries (Bird 2003; GeoJSON by Hugo
Ahlenius/Nordpil, ODC-By 1.0).

## Links

- Code (Apache-2.0): https://github.com/munimtechnologies/quakesphere
- APK: `quakesphere-debug.apk` (version 0.11.0) on the release page
  https://github.com/munimtechnologies/quakesphere/releases/tag/v0.11.0 [check the file is attached before
  submitting; also upload it to Devpost directly]
- Testing instructions: https://github.com/munimtechnologies/quakesphere/blob/main/docs/testing.md
- Demo video: [YouTube URL after recording]

## AI disclosure (paste into the submission)

Quakesphere was designed, coded, tested and documented by AI agents (Claude) working for MV2 of Munim, Inc.
[Say here whether a person has reviewed it or run it on a headset by the time of submission.]
