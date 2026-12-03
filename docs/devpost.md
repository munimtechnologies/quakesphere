# Quakesphere: Devpost submission draft

Draft text for the PICO Space Program "Build with AI" entry (Track A, Android/Kotlin), written by the AI
agents that build the app for MV2 of Munim, Inc. Anything in [brackets] is filled in only after it is true:
from a green build, an emulator run or the recorded video. Nothing here states a number that only the build
knows. Licence of this text: CC BY 4.0.

**Tagline (≤ 200 chars):** Every magnitude 6+ earthquake since 2000, at its true depth inside a see-through
Earth on your desk. Slice through a sinking plate and watch it stand alone in 3D.

**Tracks and awards to tick:** Track A (Kotlin). Bonus: Best use of Agentic Work(flow); Frontier Models
(built with Claude). [Most viral, if the video earns it.]

## Inspiration

Earthquake maps are flat. On a flat map the deep quakes, hundreds of kilometres down, are dots on top of
the shallow ones, and the most striking structure in the catalogue disappears: the plates that sink back
into the mantle at ocean trenches, traced by their own earthquakes down to about 660 km. Geophysicists see
those sheets in cross-sections. We wanted anyone to see them the way they are, in three dimensions, by
holding the Earth in front of them, and PICO OS 6's volumetric windows are the first place where that is
an everyday app rather than a lab tool.

## What it does

- A see-through Earth in a **volumetric window**, holding every magnitude 6+ earthquake from 2000 to
  December 2026 (USGS ComCat) at its real latitude, longitude and depth. Colour shows depth class, size
  shows magnitude, and a faint inner shell marks 660 km.
- **Tectonic plate boundaries** (Peter Bird's PB2002 model) traced on the surface: pale green for ridges and
  transforms, magenta where one plate sinks under another. The deep quakes sit under the magenta lines.
- **Slice anywhere.** Pick a subduction zone (Tonga-Fiji, Japan-Kurils, Andes, Indonesia, Hindu Kush),
  slice through the quake you selected, or tap two quakes to draw your own cut. Quakes inside the slice
  grow and everything else fades to a ghost, so the sinking plate stands alone in 3D, and a **second
  window** shows it side-on at true scale with its fitted dip.
- **Hands and eyes.** Look at a quake and it lights up; pinch it and a label floats above it; its card gives
  magnitude, depth, place, date and its distance from the nearest plate boundary. Grab the pedestal to turn
  the Earth; pinch with two hands to resize it.
- **Depth stretch** from true scale (where the deepest quakes reach only 11% of the way to the centre) up to
  5x.
- **Replay with spatial sound.** 26 years in 45 seconds; every M7+ quake rings from the spot where it struck,
  lower the deeper it was. The tones are synthesised in the app.
- **A guided tour** of about 100 seconds whose every number is computed from the bundled catalogue when it
  starts.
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
- Pure logic (geometry, cross-sections, dip fits, tour script, sound cues, render plan, plate distances)
  is plain Kotlin under JVM unit tests; SDK code stays thin.
- A headless build script installs the toolchain, fetches pinned data, runs the tests, builds the APK
  against SDK 6.3.4 (retrying 6.2.8), writes a data report that prints the tour exactly as narrated, and
  dumps the SDK's real API with `javap` so the next session fixes errors against real signatures. GitHub
  Actions runs it on every commit and writes the results back to the repository for the agents to read.
- The **PICO CLI** drives testing and the demo: `app install/launch/logcat`, `emulator input tap --source
  eye_hand`, `capture screenshot/record`, `perf`. The demo video is recorded by a script from a timed shot
  list.
- The full process, with its limits: [docs/agentic-workflow.md](agentic-workflow.md).

## Challenges we ran into

- **No shell, slow builds.** Every compile went through a shared queue that took hours to days, so each
  build had to return as much evidence as possible (tests, data report, API dump, demo dry run). Moving
  builds to GitHub Actions cut that round trip.
- **The frame budget.** Thousands of separate entities would never hold 90 fps in shared space; GPU
  instancing with a small, re-assigned pool of tap targets kept hand and eye input working.
- **Scripting spatial input.** Android 8+ silently drops manifest broadcasts without `-p <package>`; a review
  caught that before any emulator run. PICO Emulator 6.3.0's eye-hand input arrived mid-build and now
  drives the demo's real pinch.
- **Honest geology.** Catalogue depths are not relocated hypocentres, and the dip fits are straight lines;
  the app says so.
- [Compiler rounds: fill in from the first green build.]

## Accomplishments that we're proud of

- Seeing a subducting slab stand alone in 3D from any angle, with the rest of the world as a ghost around it.
  [Keep only after seeing it on the emulator.]
- A guided tour that cannot go stale: every caption is computed from the data.
- A complete, reproducible agent workflow, published with the code, that other builders can reuse.
- [Runs on the PICO Emulator at N fps: fill in after an emulator run with `pico-cli perf`.]

## What we learned

- PICO's own agent skills are the best specification for an agent: they change, and re-reading them each
  round caught both a performance problem and a new emulator capability.
- Keeping the logic SDK-free made most of the app testable without a device.
- [What the first compile taught: fill in.]

## What's next

- A tour stop on quakes far from any plate boundary, and a stop at the 660 km boundary.
- Passthrough placement on a real table and shared viewing for classrooms.
- A Starhold-style time machine for aftershock sequences.

## Built with

Kotlin, PICO Spatial SDK 6.3.4, Jetpack Compose, PICO CLI, Android Gradle Plugin, GitHub Actions, Claude
(Anthropic Claude Agent SDK), USGS ComCat (public domain), PB2002 plate boundaries (Bird 2003; GeoJSON by
Hugo Ahlenius/Nordpil, ODC-By 1.0).

## Links

- Code (Apache-2.0): https://github.com/munimtechnologies/quakesphere
- APK: [release URL after a green build]
- Testing instructions: https://github.com/munimtechnologies/quakesphere/blob/main/docs/testing.md
- Demo video: [YouTube URL after recording]

## AI disclosure (paste into the submission)

Quakesphere was designed, coded, tested and documented by AI agents (Claude) working for MV2 of Munim, Inc.
[Say here whether a person has reviewed it or run it on a headset by the time of submission.]
