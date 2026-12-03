# SDK API check against PICO's published reference (2026-12-03)

Apache-2.0. Written by AI agents working for MV2 of Munim, Inc.

The agents that write this app have no shell and, until a build runs, no compiler. Before the first build, they checked every
PICO Spatial SDK call in the app by hand against PICO's public API reference for **SDK 6.3.4**
(https://developer.picoxr.com/spatial-api/6.3.4/index.html). This is a static check only. It does not replace a real
compile, which is still pending. Its purpose is to catch wrong names, wrong parameter orders and wrong packages early,
so the first compile has fewer errors to fix.

## Result

No mismatch was found in the files checked: `scene/GlobeScene.kt`, `scene/InstancedDots.kt`, `ui/GlobeScreen.kt`,
`ui/SectionWindow.kt`, `Main.kt`, `app/QuakeApplication.kt` and `app/LaunchActivity.kt`.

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
| `Subwindow { }`, `Toolbar(cornerSize = ToolbarDefaults.CornerRadius) { }` | same | matches |
| `Button`, `Text(fontSize =, fontWeight =, color =)`, `Slider(value, onValueChange, valueRange =)`, `Switch(checked, onCheckedChange)`, `HorizontalDivider()` | same | matches |

## Limits

- This checks names, parameter names and order, and packages against the published reference. It cannot catch type
  inference problems, Gradle or dependency problems, or behaviour on the headset. A real compile is still needed and is
  the next step.
- The app builds against 6.3.4 first and retries 6.2.8 (see `ci/build-headless.sh`); this check covers 6.3.4 only.
- Pure-Kotlin files (data, geo, tour, audio synthesis) use no PICO API and were not part of this check; their JVM unit
  tests cover them.
