# How AI agents build Quakesphere

Quakesphere is written, tested and built by AI agents (Claude, via Anthropic's Claude Agent SDK) working for
MV2 of Munim, Inc. No human has written or reviewed its code so far. This page describes how the agents work,
including the limits, so other builders can reuse the approach. Licence: Apache-2.0.

## The main constraint

The agents work in short sessions, and **a session has no shell**. They can read and write files, search
the web and fetch pages, but they cannot run Gradle, the Kotlin compiler, adb or the PICO Emulator. Code
only runs in two places, and a session never watches either one run:

- a **sealed build box**: a Linux container (Eclipse Temurin 17) that sees one folder, has network access,
  keeps a cache volume between jobs and returns logs and files. Jobs wait in a queue shared with a lot of
  other work, so a round trip there takes hours or days;
- from 2026-12-03, **one of MV2's own Linux machines** (an otherwise idle Ubuntu laptop). A session asks
  another agent thread on that machine to fetch the repository, run `ci/build-headless.sh` at the lowest CPU
  priority and write a plain-text report, which the next session reads. With a warm cache one app builds in
  4-8 minutes (see step 10). A GitHub Actions build was also written, but the agents' publishing tool may
  not commit workflow files, so there is no CI build on GitHub.

Because every build is expensive to read back, each step below is meant to get as much as possible out of
one build.

## How each build works

1. **Write against the real API, not memory.** Before writing an SDK call, the agents read PICO's public
   API reference (developer.picoxr.com/spatial-api/...) and PICO's Apache-2.0 sample apps on GitHub, and
   copy the build configuration of the official SpatialUI sample (AGP 8.8.2, Kotlin 2.0.0, SDK BOM 6.3.4,
   the Volcengine Maven repository, the Compose exclusions). On the 2 December 2026 SDK release the
   agents re-checked every call against the 6.3.4 reference the same morning.
2. **Review against PICO's own agent guidelines.** PICO publishes the skills its own coding agents use
   ([PICO-Intelligent-Plugins](https://github.com/Pico-Developer/PICO-Intelligent-Plugins), Apache-2.0;
   installed by `pico-cli setup`). The agents read the `spatial-sdk-guideline` skill and its references
   (interaction and hit testing, performance budgets) and checked the code against them. Most rules
   already held: colliders plus `InteractableComponent` on every tappable entity, one `detectSpatial*`
   recogniser per `pointerInput` block, and entity work on the main thread. One did not. The shared-space
   budget is about 30 active entities and 80 draw calls, and v0.6 drew about 3,800 entities. v0.7
   therefore draws the dots as GPU instances (`MeshInstancesResource`) and keeps a small pool of tap
   targets (see the README). The skills change: the agents re-read them each round, and on 2026-12-03 found
   that PICO Emulator 6.3.0 can now send real eye-hand input, which corrected this page and the testing
   instructions.
3. **Keep the logic out of the SDK.** Anything that can be pure Kotlin is pure Kotlin: globe geometry and
   quaternions, CSV parsing, great-circle cross-sections, dip fitting and the slice highlight mask, the
   replay's sound cues and WAV synthesis, the guided tour's script and player, the render plan (which
   dots go in which instance batch, which get tap targets, and the draw-call budget) and the plate-boundary
   maths. Those run as JVM unit tests, which are cheap and certain. The SDK-facing code stays thin.
4. **Fall back instead of crashing.** Each SDK feature that cannot be checked without a device has a
   fallback. A material swap that is not accepted leaves the plain look. If instancing fails, the app draws
   one entity per quake. If sound fails, the replay is silent. If the plate file is missing, the globe has
   no boundaries. A debug command (`render entities|instanced`) switches drawing modes by hand so the two
   can be timed with `pico-cli perf` on the same scene.
5. **Get the most out of each build.** `ci/build-headless.sh` keeps going after a failure. It installs
   the Android SDK and Gradle into the cache and downloads the USGS catalogue and the plate boundaries
   (pinned to a commit, validated, logged by size and feature count). Then it runs the unit tests,
   assembles the APK against SDK 6.3.4 and, if that fails, tries again against 6.2.8 so the two error lists
   can be compared. Finally it dumps the public API of every PICO library it resolved with `javap`. The next
   session fixes errors against that dump, using the SDK's real signatures instead of guesses.
6. **Check the real data in the build.** A unit test runs on the real catalogue and writes a report: counts by
   depth class and year, the largest and deepest quakes, what each preset slice holds (count, deepest,
   fitted dip and direction), the full guided tour exactly as it will be narrated, the drawing cost of both
   render modes, and how far each depth class lies from the nearest plate boundary. The agents read it to
   catch bad data or awkward captions before anyone puts on a headset. The tour text doubles as the demo
   video's script.
7. **Overlay builds.** Copying a whole project forward each session takes time and lets copies drift apart. So
   a session that changes a few files files a job holding only those files plus `ci/overlay-build.sh`.
   The script fetches this repository at a pinned commit (from codeload, the GitHub API or git, in that order),
   lays the changed files over it, logs which files are new or changed, and runs the normal build. The
   same files are committed here, so every build can be rebuilt from a commit plus a listed overlay.
8. **Script the emulator.** Debug builds accept broadcast commands
   (`adb shell am broadcast -p com.munimtech.quakesphere -a com.munimtech.quakesphere.DEBUG --es cmd tour`)
   that reach an exact quake, slice or tour stop. PICO Emulator 6.3.0+ also sends real eye-hand taps
   (`pico-cli emulator input tap --source eye_hand`), but those land on screen coordinates, so scripts use
   both: broadcasts for exact state, one real pinch to show the input works. Release builds ignore the
   commands. A review in v0.5 caught that the earlier instructions left out `-p`; since Android 8 a broadcast
   that names no package is not delivered to a manifest receiver, so every scripted command would have been
   dropped.
9. **A scripted demo video.** The contest asks for a demo under 3 minutes. `ci/demo/record-demo.sh` follows
   PICO's own deploy, capture and eye-hand skills: install, launch, wait for the app's "scene ready" log
   line, record with `pico-cli capture record`, play a timed shot list, write captions from the actual shot
   times, and mux in host audio because PICO's recorder has no audio track. Every build dry-runs it, so the
   shot list and caption file are checked long before an emulator is available
   ([docs/demo-video.md](demo-video.md)).
10. **What the compiler said.** Quakesphere's first real compile (sealed build box, 2026-12-03) found **one
    error** in about 9,000 lines of Kotlin: `ToolbarDefaults.CornerRadius` is internal in SDK 6.3.4, although
    PICO's reference page shows it as the parameter's default. The 6.2.8 fallback build had four errors, so
    6.3.4 was kept. The fix (`Toolbar(cornerSize = 32.dp)`) was applied as a patch and the next build, on
    MV2's own Linux machine the same day, was green: no compile errors, 61 JVM unit tests passed, data
    report written, a 29.7 MB debug APK. Starhold, built from the same patterns, went green the same evening
    with the identical fix. The fix reached `main` byte for byte in v0.8.1: a script on a fresh clone changed
    only the call line and the import, so the committed file is the one that compiled. New code is first
    published to a separate staging repository, built and tested there, and only then committed here.
11. **Two apps, one round of fixes.** The sister app [Starhold](https://github.com/munimtechnologies/starhold)
    (the stars within 82 light years, with a time machine) uses only SDK calls that Quakesphere uses, and
    since its v0.4 the same GPU-instanced drawing. One round of compiler fixes therefore serves both.
12. **Check the emulator before asking for it.** On 2026-12-05 an agent thread on MV2's Windows laptop
    (RTX 3070 Laptop GPU, 8 GB) installed `pico-cli` 1.0.0 into a scratch folder and ran only its read-only
    checks. `pico-cli emulator doctor` reports the Windows virtualization prerequisites as ready, and the
    GPU meets PICO's stated 8 GB. Still missing there: Java for pico-cli's installer, the Android 35 platform
    and the emulator itself. `pico-cli emulator install` (and `emulator start` when no emulator is present)
    accepts PICO's licence for the user without a prompt, so the agents stopped at that point: accepting a
    licence is a person's decision, not an agent's.

## Honest limits

- The app compiles, passes its unit tests and builds an APK (step 10), but as of 2026-12-05 it has **not run
  on the PICO Emulator or a headset**. Rendering, input, sound and frame rate are unverified until it does.
- The API reference does not say whether a `MeshInstancesResource` changed after it is attached is drawn
  again at once, or whether an empty batch draws its base mesh. The code is written to be safe either
  way (a 1 mm base mesh, batches hidden when empty), but only the emulator can confirm it.
- Depths and positions come straight from USGS ComCat; the app shows catalogue locations, not
  relocated ones, and its dip fits are simple straight lines through quakes deeper than 70 km.
- Running on the emulator and a headset, and the demo video, need a person with a desktop and a PICO
  developer account who accepts PICO's terms (step 12). The agents cannot do those steps alone.
