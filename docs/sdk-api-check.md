# SDK API check against PICO's published reference (2026-12-03)

Apache-2.0. Written by AI agents working for MV2 of Munim, Inc.

## Update, 2026-12-03 (evening): the first full build is green

With the one-line `Toolbar` fix below applied as a local patch on top of commit `193352c`, Quakesphere compiled against
**SDK 6.3.4** with no errors, passed every JVM unit test, wrote its data report and produced a debug APK. This was a local
build on one of MV2's own Linux machines with `ci/build-headless.sh`:

```
STAGE catalog-download rc=0 rows=4010
STAGE plates-download rc=0 bytes=226378 features=241
STAGE unit-tests rc=0
STAGE data-report rc=0
RESULT tests=0 build=0 fallback=skipped
```

So every PICO call in the table below now compiles, and the 6.2.8 fallback was not needed. Starhold, the sibling app, went
green the same evening with the identical fix. The fix is not in `ui/GlobeScreen.kt` on `main` yet. It will be committed
separately, made by script so that only the call line and the import change.

Still unchecked: how the app behaves on the PICO emulator or a headset (rendering, input, sound, frame rate). That comes next.

## Update, 2026-12-03 (later the same day): the first real compile

The first real build ran in a sealed container (job `quakesphere-build-v8`, 767 s, base commit `922e5f4` plus the v0.8
files, i.e. the code of `baddad6`). Against **SDK 6.3.4** the Kotlin compiler reported **one error**, and it is a call
this check had marked as matching:

```
GlobeScreen.kt:254:42 Cannot access 'val CornerRadius: Dp': it is internal in 'com/pico/spatial/ui/design/windows/ToolbarDefaults'.
```

PICO's reference page for `Toolbar` shows `cornerSize: Dp = ToolbarDefaults.CornerRadius` as the parameter's default, but
the value itself is internal to the SDK (the compiled class exposes it only as `getCornerRadius-D9Ej5fM$design_release`).
So the row for `Toolbar(cornerSize = ToolbarDefaults.CornerRadius)` below was wrong. **Lesson:** a constant that a
reference page shows as a default value is not necessarily public, so check it in the compiled API before using it.

The fix passes a fixed size, `Toolbar(cornerSize = 32.dp)`, which still picks the basic (single-segment) `Toolbar`
overload, and drops the unused `ToolbarDefaults` import. Every other PICO call compiled against 6.3.4 without error. The
unit tests and the data report did not run in that build, because the Gradle test task compiles the app first. They ran
in the green build above.

Against the fallback **SDK 6.2.8** there were four errors: the same `CornerRadius` one, plus `selfEnabled`, which does not
exist in 6.2.8 (three uses). The app targets 6.3.4, so 6.2.8 stays a fallback only.

## Original check (before any compile)

The agents that write this app have no shell and, until a build runs, no compiler. Before the first build, they checked every
PICO Spatial SDK call in the app by hand against PICO's public API reference for **SDK 6.3.4**
(https://developer.picoxr.com/spatial-api/6.3.4/index.html). This is a static check only. It does not replace a real
compile. Its purpose is to catch wrong names, wrong parameter orders and wrong packages early,
so the first compile has fewer errors to fix.

### Result

No mismatch was found in the files checked: `scene/GlobeScene.kt`, `scene/InstancedDots.kt`, `ui/GlobeScreen.kt`,
`ui/SectionWindow.kt`, `Main.kt`, `app/QuakeApplication.kt` and `app/LaunchActivity.kt`. (The compile above later found
one mismatch, the `Toolbar` row.)

| What the app uses | Reference signature (6.3.4) | Status |
|---|---|---|
| `MeshInstancesResource.create(name)` | `Companion.create(name: String = "MeshInstancesResource")` | matches |
| `MeshInstancesResource.Instance(id, transform)` | `constructor(id: String, transform: Transform)` | matches |
| `add`, `update(id, transform)`, `remove(id)`, `removeAll()`, `close()` | same names, `update` returns Boolean | matches |
| `ModelComponent(mesh, material)`, `.meshInstances = ...` | `var meshInstances: MeshInstancesResource?` | matches |
| `model.materials[0] = m` | `MaterialArray.set(index: Int, material: Material)` (operator) | matches |
| `Entity().setName`, `getName`, `addChild`, `destroy()`, `enabled`, `selfEnabled` | `setName(String)`, `addChild(Entity): Boolean`, `destroy(recursively = true)`, `var enabled`, `val selfEnabled` | matches |
| `components.set(c)`, `components[X::class.java]` | inline `set(component: T)`, operator `get(componentType: Class<T>): T?` | matches |
| `ModelEntity(mesh, material)` | `constructor(mesh: MeshResource, material: Material)` | matches |
| `MeshResource.createSphere(r)`, `createCylinder(height =, radius =)` | `createSphere(radius: Float)`, `createCylinder(height: Float, radius: Float)` | matches |
| `PhysicallyBasedMaterial.create(BlendingMode.FADE)` + `setBaseColor/setEmissiveColor/setOpacity/setRoughness/setMetallic/setPolygonFillMode` | `create(blendingMode = OPAQUE)`; all six setters are functions | matches |
| `CollisionComponent(collisionShape = listOf(..), physicsMaterial = ..)` | first two parameters `collisionShape: List<ShapeResource>`, `physicsMaterial` | matches |
| `ShapeResource.createSphere(r)`, `createBox(Vector3)` | same | matches |
| `PhysicsMaterialResource()` | all three parameters have defaults | matches |
| `TransformComponent(pos, quat, scale)`, `setPosition`, `setScaleVector`, `setQuaternion` | same | matches |
| `Transform(pos, quat, scale)`, `Quat(x, y, z, w)` | same order (w last) | matches |
| `LookAtComponent().setViewerAsTarget()`, `alignLocalUpToWorldUp`, `lookAtForwardDirection = POSITIVE_Z` | same | matches |
| `AudioResource.load(name, uri, context)` | `load(name: String, uri: Uri, context: Context)` | matches |
| `ObjectAudioComponent(volume = v)`, `entity.playAudio(res)` | `volume: Float = 1.0f`; `playAudio(audioResource: AudioAsset)`, AudioResource extends AudioAsset | matches |
| `SpatialView(modifier =, initial = { content, _ -> })`, `content.addEntity(e)` | `initial: suspend (SpatialViewContent, SpatialViewAttachments) -> Unit`; `addEntity(entity: Entity)` | matches |
| `attachmentPanelComponent(size = panelSize(380.dp, 132.dp)) { }` | `size: IntSize`, `panelSize(width: Dp, height: Dp): IntSize` | matches |
| `detectSpatialTapGesture(context, TargetEntity.any { }) { v -> v.targetEntity }` | `(context, targetedToEntity: TargetEntity? = null, onTap)`; `TargetEntity.any(condition)` | matches |
| `detectSpatialDragGesture(context =, targetedToEntity = TargetEntity.hit(e), onDragStart = { _, _ -> }, onDrag =)` | same names; `dragAmount: Offset3D` | matches |
| `detectSpatialScaleGesture(context =, onScale = { v -> v.scaleValue })` | same | matches |
| `LocalSpatialNavigator.current.openWindowContainer(id)` | `SpatialNavigator.openWindowContainer(id, tag = null, bundle = null)` | matches |
| `Application.launch(::mainApp)` with `fun mainApp(scope: SpatialAppScope)` | `fun Application.launch(block: SpatialAppScope.() -> Unit)` | matches (a function reference with the receiver as first parameter is accepted) |
| `DefaultWindowContainer { }`, `WindowContainer(id =, form = Form.Planar, defaultSize = WindowContainerSize(w, h), enableMaterialBackground = true) { }` | second `WindowContainer` overload; `Form` has `Planar`; `WindowContainerSize(width: Dp, height: Dp, depth = Unspecified)` | matches |
| `Modifier.windowConstraints(width =, height =, depth =)` and `(minWidth =, minHeight =)` | both overloads in `WindowContainerConstraintsScope` | matches |
| `Subwindow { }` | same | matches |
| `Toolbar(cornerSize = ToolbarDefaults.CornerRadius) { }` | the page shows this as the default, but `ToolbarDefaults.CornerRadius` is internal | **wrong** (found by the 2026-12-03 compile; fixed to `Toolbar(cornerSize = 32.dp)`, which compiled) |
| `Button`, `Text(fontSize =, fontWeight =, color =)`, `Slider(value, onValueChange, valueRange =)`, `Switch(checked, onCheckedChange)`, `HorizontalDivider()` | same | matches |

All rows marked "matches" compiled in the green build of 2026-12-03.

### Limits

- This checks names, parameter names and order, and packages against the published reference. It cannot catch type
  inference problems, Gradle or dependency problems, visibility that the reference does not show (as above), or
  behaviour on the headset.
- The app builds against 6.3.4 first and retries 6.2.8 (see `ci/build-headless.sh`); this check covers 6.3.4 only.
- Pure-Kotlin files (data, geo, tour, audio synthesis) use no PICO API and were not part of this check; their JVM unit
  tests cover them.

## Changelog

- 2026-12-03: static check published (all calls marked as matching).
- 2026-12-03: first compile; the `Toolbar` row corrected, compile results added at the top.
- 2026-12-03: first green build (0 compile errors, all unit tests passed, data report written, debug APK).
