# Changelog

Quakesphere is made with AI agents working for MV2 of Munim, Inc. Code: Apache-2.0. Every version below was
compiled against the PICO Spatial SDK 6.3.4 and passed its unit tests on Linux (in a sealed build box, or on
MV2's own Ubuntu machine where noted) before it was committed; the changed source files are committed byte for
byte as they were built. It has not yet run on the PICO emulator or a headset.

## v0.11.0 (2026-12-08)

Built on MV2's own Ubuntu machine (thread "PICO overlay build 5") on main (v0.10.0, `601904c`) with the overlay
`quakesphere-v011b` from staging `99b1c2e`: 0 compile errors, 0 warnings, 16 test suites and 83 tests passed,
debug APK 29.7 MB.

**Every quake the filter names is now shown**
- Fixed: the magnitude sliders hold single-precision numbers, and 6.3 in single precision is 6.3000002, a hair
  above the catalogue's 6.3. Up to v0.10.0 the setting "M6.3 and larger", which is where the app opens, hid
  every quake of exactly magnitude 6.3: 427 of the 1,957 M6.3+ quakes (about a fifth). The same happened at
  M6.4, M6.8, M6.9, M7.3 and other settings. The globe, the replay sound, the live feed, the slice window, the
  plates-side-by-side view and the tour now all use one threshold (`ui/MagFilter.kt`) that equals the magnitude
  on the panel.
- The M6.3+ slice numbers quoted for v0.9.0 and v0.10.0 came from unit tests, which used the exact value, so
  they describe what the app shows from this version on.

**Guided tour**
- When the filter hides part of the catalogue, the welcome caption now also says how many quakes are on show,
  for example "Now the 1,957 of magnitude 6.3 or more are on show; lower the magnitude slider to see them all."

**Demo and version**
- The APK now reports version 0.11.0 (versionCode 11); it had said 0.8.0 since v0.8.
- Demo shot list (`ci/demo/shots.txt`): shows every M6+ quake (`minmag 6`) so the tour's numbers match the
  dots, adds the plates-side-by-side view after the Andes slice, says "About 4,000 quakes", and ends at 173 s in
  a 178 s recording (under the contest's 3 minutes). The build's dry run of the recording script passed.

**How it was built.** The shared build queue had no free memory, so the build ran on MV2's idle Ubuntu laptop:
the overlay
[`overlays/quakesphere-v011b`](https://github.com/munimtechnologies/pico-contest-staging/tree/main/overlays/quakesphere-v011b)
was laid over main by `ci/overlay-build.sh`; the patch script counts every edit and the build log shows each
count at 1. New tests: MagFilterTest (every slider step from 2.5 to 8.0, and the bundled catalogue: 1,957 M6.3+
quakes, 1,530 shown before the fix, 1,957 now), TourShownTest (3 tests). The patch is a fixed set of text edits
on a pinned commit, so the files committed here were written again from the same overlay by the same script in
a sealed job (`quakesphere-v011-build-v3`, which runs no compiler) and compared with the built files' SHA-256
values one by one; all matched.

## v0.10.0 (2026-12-07)

Built as job `quakesphere-compare-build-v1` on base `c8640c5` with the v0.9.0 change set replayed first: 0 compile
errors, 0 warnings, 14 test suites and 77 tests passed, debug APK 29.7 MB.

**Sinking plates side by side**
- New view in the cross-section window: every ready-made slice's sinking plate drawn as one straight line from a
  shared starting point at 70 km depth down to that slice's deepest quake. Across and down share one scale, so the
  angle on screen is the plate's average dip, and the 660 km boundary is marked.
- Open it with the side-panel button **"Compare the plates side by side"**; the buttons under the plot go back
  to a single slice. Choosing any slice elsewhere also closes it.
- Only slices whose deep quakes pass the v0.9.0 sheet rule (at least 8 quakes deeper than 70 km and r2 >= 0.5)
  are drawn. The legend names each slice in its line's colour and says why one is left out.
- It follows the magnitude filter, and the picture changes with it:

| Slice | M6.0+ deep quakes | dip | r2 | deepest | horizontal run | drawn |
|---|---|---|---|---|---|---|
| Indonesia | 15 | 68.3 deg north | 0.94 | 649 km | 230 km | yes |
| Tonga-Fiji | 66 | 42.7 deg west | 0.84 | 688 km | 670 km | yes |
| Andes | 27 | 37.4 deg east | 0.92 | 579 km | 665 km | yes |
| Japan-Kurils | 10 | 24.4 deg northwest | 0.99 | 586 km | 1,139 km | yes |
| Hindu Kush | 27 | (15.1 deg) | 0.16 | 231 km | | no, not one sheet |

  At M6.3+ Japan-Kurils drops out (7 deep quakes, too few for a fit) and three are drawn: Indonesia 66.9 deg,
  Tonga-Fiji 41.1 deg, Andes 40.0 deg.

(From the build's SlabCompareTest output. These are straight-line averages through USGS catalogue depths, not
relocated hypocentres; real slabs bend. The view shows known geology at a glance. It is not a new measurement.)

**Other**
- Debug command `compare` (and `compare off`) over adb, for scripted screenshots and the demo recording.
- New files: `geo/SlabCompare.kt` (pure Kotlin), `ui/SlabCompareView.kt`, `SlabCompareTest.kt` (3 tests: the
  bundled catalogue, an empty catalogue, and the run growing as the dip flattens).

**How it was built.** The change was stacked on the v0.9.0 change set inside the build box: the patch script
cloned the public staging repo
[munimtechnologies/pico-contest-staging](https://github.com/munimtechnologies/pico-contest-staging) at `6e8a595`,
replayed `overlays/quakesphere-indonesia`, then applied `overlays/quakesphere-compare`. The script counts every
edit it makes and the build log shows each count at 1. The built files were copied back unchanged.

## v0.9.0 (2026-12-07)

Built as job `quakesphere-indonesia-build-v1` on base `c8640c5`: 0 compile errors, 0 warnings, 13 test suites
and 74 tests passed, debug APK 29.7 MB.

**Slices that show a sinking plate where the data has one**
- **Indonesia, re-aimed.** The old preset crossed Java, where the catalogue holds only 5 large quakes and no
  dip could be fitted. The new slice runs due north along 120.75 E from 11.0 S to 4.0 S (778 km long, 400 km
  wide each side, because the deep quakes spread along the arc), across the Sunda slab under the Flores Sea.
  At M6.0+ it holds 38 quakes, 15 deeper than 70 km (the deepest 649 km), and they fit one sheet dipping
  **68.3 degrees to the north** (r2 0.94). At M6.3+: 9 deep quakes, 66.9 degrees, r2 0.96. This is by far the
  steepest of the app's preset slabs.
- **Japan-Kurils, re-aimed** from the Japan Trench (38.5 N, 144.5 E) to the Sea of Japan coast (44.5 N,
  128.0 E), 1,524 km long, so the 2011 Tohoku quake lies in the slice. At M6.0+: 85 quakes, 10 deeper than
  70 km down to 586 km, a sheet dipping **24.4 degrees** to the northwest (r2 0.99). At M6.3+ only 7 are deep,
  so no dip is shown.
- **No dip for a weak fit.** The slice window now shows a dip only when the straight-line fit explains at least
  half of the scatter (r2 >= 0.5), and says why when it doesn't. The Hindu Kush, where the deep quakes do not
  lie on one sheet (r2 0.16 at M6.0+, 0.32 at M6.3+), now shows none; Tonga-Fiji (about 41-43 degrees,
  r2 0.80-0.84) and the Andes (about 37-40 degrees, r2 0.92-0.94) still do.

| Preset | M6.0+ in slice | deeper than 70 km | dip | r2 | shown |
|---|---|---|---|---|---|
| Tonga-Fiji | 97 | 66 | 42.7 deg | 0.84 | yes |
| Andes | 37 | 27 | 37.4 deg | 0.92 | yes |
| Japan-Kurils | 85 | 10 | 24.4 deg | 0.99 | yes |
| Indonesia | 38 | 15 | 68.3 deg | 0.94 | yes |
| Hindu Kush | 32 | 27 | (15.1 deg) | 0.16 | no |

(From the build's SheetRuleTest output. Depths are USGS catalogue depths, not relocated hypocentres, and each
dip is one straight line through the deep quakes.)

**Guided tour**
- New stop, **"Far from any plate edge"**: the M6.3+ quake farthest from any PB2002 plate boundary, found
  on the device when the tour starts (a quick pass over about 3,000 boundary dots, then exact distances for the
  12 farthest). With the bundled catalogue it is the magnitude 6.7 quake 14 km SW of Puako, Hawaii, on
  15 October 2006, 3,528 km from the nearest boundary, with a line on why Hawaii shakes. The stop is left out if
  no quake is at least 500 km from a boundary.
- The tour is 9 stops and 102 seconds (other stops were shortened by 1-3 s each; a test keeps it under 110 s).

**Build**
- The SDK 6.3.4 Toolbar fix (`Toolbar(cornerSize = 32.dp)`) stays in place.
- New tests: SectionIndonesiaTest, SectionJapanTest, SheetRuleTest, TourFarStopTest, TourReportTest (it prints
  the whole tour as narrated and a search over 1,400 km slices through NE Japan, Izu-Bonin and the Kurils).

**How it was built.** The sealed build box only sees a small folder, so the change was laid over the
published commit by `ci/overlay-build.sh` from the public staging repo
[munimtechnologies/pico-contest-staging](https://github.com/munimtechnologies/pico-contest-staging)
(`overlays/quakesphere-indonesia`), and the built files were copied back unchanged. The new slice positions
were chosen by hand calculation from the bundled USGS catalogue first; the build's test output confirmed them
(15 deep quakes and about 68 degrees predicted, 15 and 68.3 measured).
