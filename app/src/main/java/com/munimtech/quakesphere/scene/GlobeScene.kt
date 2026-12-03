// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.scene

import android.content.Context
import android.net.Uri
import android.util.Log
import com.munimtech.quakesphere.audio.Tones
import com.munimtech.quakesphere.data.Quake
import com.munimtech.quakesphere.geo.BoundaryDot
import com.munimtech.quakesphere.geo.CrossSection
import com.munimtech.quakesphere.geo.DepthClass
import com.munimtech.quakesphere.geo.GlobeMath
import com.munimtech.quakesphere.geo.SectionMath
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.LookAtComponent
import com.pico.spatial.core.ecs.LookAtForwardDirection
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PolygonFillMode
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import java.io.File
import kotlin.math.roundToInt

/**
 * The 3D content of the volume: a wireframe Earth, a faint shell at the 660 km boundary, the tectonic plate
 * boundaries traced on the surface (PB2002; magenta where one plate sinks under another), one glowing dot per
 * earthquake at its true (or exaggerated) depth, a selection halo with a floating label, the outline of the
 * current cross-section cut, a small pool of positional sound emitters for the replay, and a pedestal the
 * user grabs to turn the globe. While a cut is open, the quakes inside it are drawn larger and every quake
 * outside it fades to a faint ghost, so the sinking plate stands out on the globe itself and not only in the
 * section window. Every method must run on the main thread.
 *
 * Two ways to draw the dots (see [RenderPlan]): GPU instances, a few batches for thousands of dots, with a
 * small pool of invisible tap targets on the largest dots on show (the default from v0.7); or one entity per
 * quake, each with its own collider (v0.6 and earlier). If instancing fails at runtime the scene falls back to
 * entities by itself; `adb ... --es cmd render --es arg entities|instanced` switches by hand for comparison.
 * The plate boundaries (a few thousand dots) are only drawn as instances; in entity mode they are left out.
 */
class GlobeScene {
    companion object {
        private const val TAG = "GlobeScene"

        /** Globe radius in metres. */
        const val R = 0.25f
        val GLOBE_CENTER = Vector3(0f, 0.05f, 0f)
        private const val CATALOG_PREFIX = "q:"
        private const val LIVE_PREFIX = "l:"

        /** Draw the dots as GPU instances; false = one entity per quake, as up to v0.6. */
        const val PREFER_INSTANCED = true

        /** Radius of the shared unit dot mesh (1 mm); every instance is scaled up from it. */
        private const val UNIT_R = 0.001f

        /** Dots used to outline a cut: along the surface, along 700 km depth, and down each end. */
        private const val CUT_ARC_DOTS = 36
        private const val CUT_POST_DOTS = 10
        private const val CUT_DOTS = 2 * CUT_ARC_DOTS + 2 * CUT_POST_DOTS
        private const val CUT_DOT_R = 0.0022f
        private const val CUT_FLOOR_KM = 700.0

        /** Plate-boundary dots: radius (metres) and how far above the surface they sit (fraction of R). */
        private const val PLATE_DOT_R = 0.0011f
        private const val PLATE_LIFT = 1.004

        /** Size of a marker inside the open cut, relative to its normal size. */
        private const val CUT_HIGHLIGHT = 1.8f

        /** Opacity of a marker outside the open cut: still there for context, but out of the way. */
        private const val CUT_GHOST_OPACITY = 0.14f

        /** Sound emitters reused round-robin; more than enough for the replay's at most 3 tones per frame. */
        private const val SOUND_POOL = 8

        /** Tap targets are re-aimed at most this often (the replay changes what is on show every frame). */
        private const val PICK_REFRESH_NS = 400_000_000L

        private val NO_TURN = Quat(0f, 0f, 0f, 1f)

        fun isMarker(e: Entity): Boolean {
            val n = e.getName()
            return n.startsWith(CATALOG_PREFIX) || n.startsWith(LIVE_PREFIX)
        }
    }

    /** Rotating root: everything that turns with the Earth hangs under it. */
    val root = Entity().apply { setName("globe-root") }
    private val catalogRoot = Entity().apply { setName("catalog-root") }
    private val liveRoot = Entity().apply { setName("live-root") }
    private val cutRoot = Entity().apply { setName("cut-root") }
    private val pickRoot = Entity().apply { setName("pick-root") }
    private val plateRoot = Entity().apply { setName("plate-root") }

    private val meshCache = HashMap<Int, MeshResource>()
    private val shapeCache = HashMap<Int, ShapeResource>()
    private val physics = PhysicsMaterialResource()
    private val depthMaterials = HashMap<DepthClass, PhysicallyBasedMaterial>()
    private val ghostMaterials = HashMap<DepthClass, PhysicallyBasedMaterial>()
    private var unitMeshOrNull: MeshResource? = null

    /** False once swapping a marker's material has failed (entity mode); the cut then only enlarges, as in v0.5. */
    private var ghostsWork = true

    /** True while the dots are drawn as GPU instances. */
    var instanced = PREFER_INSTANCED
        private set

    private val shell: ModelEntity
    private val shell660: ModelEntity
    private val halo: ModelEntity
    val pedestal: ModelEntity

    /** Floating label above the selected quake; gets its panel from the UI via [attachLabel]. */
    private val label = Entity().apply { setName("label") }
    private var labelAttached = false

    private val emitters = ArrayList<Entity>()
    private val tones = arrayOfNulls<AudioResource>(Tones.BANDS)
    private var nextEmitter = 0
    private var soundReady = false

    private val catalogSet = MarkerSet(CATALOG_PREFIX, catalogRoot, "catalog")
    private val liveSet = MarkerSet(LIVE_PREFIX, liveRoot, "live")
    private val sets = listOf(catalogSet, liveSet)
    private var liveMode = false

    private val cutMaterial: PhysicallyBasedMaterial
    private val cutDots = ArrayList<ModelEntity>()
    private var cutLayer: InstancedDots? = null
    private var cut: CrossSection? = null

    /** Plate boundaries: the dots to draw, and two batches (ordinary boundaries, subduction zones). */
    private var plateDots: List<BoundaryDot> = emptyList()
    private var plateLayers: List<InstancedDots> = emptyList()
    private var platesWanted = true
    private val plateMaterial: PhysicallyBasedMaterial
    private val subductionMaterial: PhysicallyBasedMaterial

    private val pickers = ArrayList<Entity>()
    private val pickerKeys = ArrayList<Int>()
    private var pickDirty = false
    private var lastPickNs = 0L

    private var exaggeration = 3.0
    private var globeScale = 1f
    private var yaw = 0.0
    private var pitch = 0.0

    /** Bumped whenever markers are rebuilt, so the UI loop knows to re-apply its filters. */
    var version = 0
        private set
    var selected: Quake? = null
        private set

    init {
        place(root, GLOBE_CENTER)
        root.addChild(catalogRoot)
        root.addChild(liveRoot)
        root.addChild(cutRoot)
        root.addChild(pickRoot)
        root.addChild(plateRoot)
        liveRoot.enabled = false
        cutRoot.enabled = false

        shell = ModelEntity(MeshResource.createSphere(R), wire(Color4(0.45f, 0.70f, 1.0f, 1f), 0.35f))
        shell.setName("earth-shell")
        root.addChild(shell)

        shell660 = ModelEntity(MeshResource.createSphere(R), wire(Color4(0.55f, 0.55f, 0.95f, 1f), 0.18f))
        shell660.setName("shell-660km")
        root.addChild(shell660)

        halo = ModelEntity(MeshResource.createSphere(1f), wire(Color4(1f, 1f, 1f, 1f), 0.9f))
        halo.setName("halo")
        halo.enabled = false
        root.addChild(halo)

        label.enabled = false
        root.addChild(label)

        repeat(SOUND_POOL) { i ->
            val e = Entity()
            e.setName("sound:$i")
            root.addChild(e)
            emitters += e
        }

        cutMaterial = PhysicallyBasedMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setEmissiveColor(Color4(0.9f, 0.9f, 0.9f, 1f))
            setOpacity(0.85f)
        }

        // Boundaries: a pale green-white line for ridges and transforms, magenta where a plate sinks. Neither
        // colour is used for a depth class (orange, yellow, blue), so a boundary never reads as a quake.
        plateMaterial = PhysicallyBasedMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(Color4(0.62f, 1.0f, 0.80f, 1f))
            setEmissiveColor(Color4(0.50f, 0.85f, 0.66f, 1f))
            setOpacity(0.7f)
        }
        subductionMaterial = PhysicallyBasedMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(Color4(0.95f, 0.38f, 1.0f, 1f))
            setEmissiveColor(Color4(0.80f, 0.30f, 0.85f, 1f))
            setOpacity(0.85f)
        }

        val stand = PhysicallyBasedMaterial.create().apply {
            setBaseColor(Color4(0.16f, 0.17f, 0.20f, 1f))
            setRoughness(0.6f)
            setMetallic(0.3f)
        }
        pedestal = ModelEntity(MeshResource.createCylinder(height = 0.03f, radius = 0.15f), stand)
        pedestal.setName("pedestal")
        place(pedestal, Vector3(GLOBE_CENTER.x, GLOBE_CENTER.y - R - 0.06f, GLOBE_CENTER.z))
        pedestal.components.set(
            CollisionComponent(
                collisionShape = listOf(ShapeResource.createBox(Vector3(0.30f, 0.05f, 0.30f))),
                physicsMaterial = physics,
            )
        )
        pedestal.components.set(InteractableComponent())
        pedestal.components.set(HoverEffectComponent())

        applyExaggeration(exaggeration)
    }

    // ---------------------------------------------------------------- the two sets of dots

    /**
     * The dots of one catalogue (the 2000-2026 catalogue or the live week): what is on show, what lies inside
     * the open cut, and how each dot is drawn right now.
     */
    private inner class MarkerSet(val prefix: String, val parent: Entity, val kind: String) {
        var quakes: List<Quake> = emptyList()
        var mags = DoubleArray(0)
        var shown = BooleanArray(0)
        var inCut = BooleanArray(0)

        /** Entity mode: one entity per dot, and whether it currently wears the faded material. */
        val entities = ArrayList<ModelEntity>()
        var ghost = BooleanArray(0)

        /** Instanced mode: the batch (group key) holding each dot, -1 when it is not on show. */
        var slot = IntArray(0)
        val groups = HashMap<Int, InstancedDots>()

        fun id(i: Int): String = prefix + i

        fun load(list: List<Quake>) {
            quakes = list
            mags = DoubleArray(list.size) { list[it].mag }
            shown = BooleanArray(list.size) { true }
            inCut = cutMask(list)
            ghost = BooleanArray(list.size)
            slot = IntArray(list.size) { -1 }
        }

        fun scaleOf(i: Int): Float = if (i < inCut.size && inCut[i]) CUT_HIGHLIGHT else 1f

        fun wantsGhost(i: Int): Boolean = cut != null && !(i < inCut.size && inCut[i])

        /** Removes whatever currently draws these dots (entities and batches). */
        fun teardown() {
            entities.forEach { it.destroy() }
            entities.clear()
            groups.values.forEach {
                try {
                    it.clear()
                } catch (t: Throwable) {
                    // A broken batch (instancing unsupported) is hidden and left alone.
                    it.entity.enabled = false
                }
            }
            ghost = BooleanArray(quakes.size)
            slot = IntArray(quakes.size) { -1 }
        }

        fun buildEntities() {
            quakes.forEachIndexed { i, q ->
                val e = makeMarker(q, id(i), parent)
                e.enabled = shown[i]
                entities += e
            }
            placeAll()
        }

        fun buildInstanced() {
            for (i in quakes.indices) sync(i, force = true)
        }

        /** Shows exactly the dots for which [vis] is true; true if anything changed. */
        fun applyVisibility(vis: (Quake) -> Boolean): Boolean {
            var changed = false
            for (i in quakes.indices) {
                val v = vis(quakes[i])
                if (v != shown[i]) {
                    shown[i] = v
                    changed = true
                    if (instanced) sync(i, force = false) else if (i < entities.size) entities[i].enabled = v
                }
            }
            return changed
        }

        /** Re-places every dot (new depth stretch or new cut) and refreshes the faded look. */
        fun placeAll() {
            if (instanced) {
                for (i in quakes.indices) sync(i, force = true)
                return
            }
            for (i in entities.indices) place(entities[i], markerPosition(quakes[i]), scale = scaleOf(i))
            applyGhostsEntityMode()
        }

        /** Instanced mode: moves dot [i] into the batch it belongs to now, or out of all batches when hidden. */
        fun sync(i: Int, force: Boolean) {
            val q = quakes[i]
            val want = if (shown[i]) RenderPlan.groupKey(DepthClass.of(q.depthKm).ordinal, wantsGhost(i)) else -1
            val have = slot[i]
            if (want == have && !force) return
            if (have >= 0 && have != want) groups[have]?.remove(id(i))
            if (want >= 0) groupFor(want).put(id(i), dotTransform(q, scaleOf(i)))
            slot[i] = want
        }

        private fun groupFor(key: Int): InstancedDots = groups.getOrPut(key) {
            val c = DepthClass.entries[RenderPlan.depthClassOf(key)]
            val look = if (RenderPlan.isGhost(key)) ghostFor(c) else materialFor(c)
            InstancedDots("dots-$kind-$key", unitMesh(), look, parent)
        }

        /** Entity mode: fades every dot outside the open cut by swapping its material (only the ones that change). */
        fun applyGhostsEntityMode() {
            if (!ghostsWork) return
            for (i in entities.indices) {
                val want = wantsGhost(i)
                if (want != ghost[i]) {
                    if (!setLook(entities[i], quakes[i], want)) return
                    ghost[i] = want
                }
            }
        }

        fun batches(): Int = groups.values.count { it.size > 0 }
    }

    private fun unitMesh(): MeshResource =
        unitMeshOrNull ?: MeshResource.createSphere(UNIT_R).also { unitMeshOrNull = it }

    /**
     * Rebuilds how the dots of [only] (or of both sets) are drawn, in the current mode. If instancing fails,
     * every set falls back to one entity per dot, for good.
     */
    private fun rebuild(only: MarkerSet?) {
        val targets = if (only == null) sets else listOf(only)
        if (instanced) {
            try {
                for (s in targets) {
                    s.teardown()
                    s.buildInstanced()
                }
                pickDirty = true
                return
            } catch (t: Throwable) {
                Log.w(TAG, "GPU instancing unavailable; drawing one entity per quake", t)
                instanced = false
                hidePickers()
                for (s in sets) s.teardown()
                for (s in sets) s.buildEntities()
                layoutCut()
                layoutPlates()
                return
            }
        }
        for (s in targets) {
            s.teardown()
            s.buildEntities()
        }
    }

    /** Switches between GPU instances and one entity per quake (debug command `render`). Returns the mode now in use. */
    fun setInstanced(on: Boolean): Boolean {
        if (on == instanced) return instanced
        for (s in sets) s.teardown()
        instanced = on
        if (!on) hidePickers()
        rebuild(null)
        layoutCut()
        layoutPlates()
        selected?.let { showHalo(it) }
        version++
        Log.i(TAG, "render mode: ${renderSummary()}")
        return instanced
    }

    /** One line on how the scene is drawn now, for the side panel and the test log. */
    fun renderSummary(): String {
        val shown = (if (liveMode) liveSet else catalogSet).shown.count { it }
        return if (instanced) {
            val batches = sets.sumOf { it.batches() } + if ((cutLayer?.size ?: 0) > 0) 1 else 0
            "GPU instances: $shown dots in $batches batches, ${pickers.count { it.selfEnabled }} tap targets" +
                (if (plateLayers.isNotEmpty()) ", plate boundaries ${plateDotsDrawn()} dots in ${plateLayers.size} batches" else "")
        } else {
            "one entity per quake: $shown dots" + (if (plateDots.isNotEmpty()) " (plate boundaries need instancing; hidden)" else "")
        }
    }

    // ---------------------------------------------------------------- building

    fun setCatalog(quakes: List<Quake>) {
        catalogSet.load(quakes)
        rebuild(catalogSet)
        version++
    }

    fun setLive(quakes: List<Quake>) {
        liveSet.load(quakes)
        rebuild(liveSet)
        version++
    }

    private fun sizeKey(radius: Float): Int = (radius * 20000f).roundToInt().coerceAtLeast(1)

    /** Colliders are a little larger than the visible dot so small quakes are easy to point at. */
    private fun shapeFor(key: Int): ShapeResource =
        shapeCache.getOrPut(key) { ShapeResource.createSphere(key / 20000f * 1.8f + 0.004f) }

    private fun makeMarker(q: Quake, name: String, parent: Entity): ModelEntity {
        val key = sizeKey((GlobeMath.markerRadiusFraction(q.mag) * R).toFloat())
        val mesh = meshCache.getOrPut(key) { MeshResource.createSphere(key / 20000f) }
        val e = ModelEntity(mesh, materialFor(DepthClass.of(q.depthKm)))
        e.setName(name)
        e.components.set(CollisionComponent(collisionShape = listOf(shapeFor(key)), physicsMaterial = physics))
        e.components.set(InteractableComponent())
        // System hover highlight: the dot the user is looking at (eye tracking) or pointing at lights up.
        e.components.set(HoverEffectComponent())
        place(e, markerPosition(q))
        parent.addChild(e)
        return e
    }

    private fun dotTransform(q: Quake, k: Float): Transform {
        val s = (GlobeMath.markerRadiusFraction(q.mag) * R).toFloat() * k / UNIT_R
        return Transform(markerPosition(q), NO_TURN, Vector3(s, s, s))
    }

    private fun materialFor(c: DepthClass): PhysicallyBasedMaterial =
        depthMaterials.getOrPut(c) {
            PhysicallyBasedMaterial.create().apply {
                setBaseColor(Color4(c.r, c.g, c.b, 1f))
                setEmissiveColor(Color4(c.r * 0.8f, c.g * 0.8f, c.b * 0.8f, 1f))
                setRoughness(0.4f)
                setMetallic(0f)
            }
        }

    /** The same depth colour, faded: for quakes outside the open cut. */
    private fun ghostFor(c: DepthClass): PhysicallyBasedMaterial =
        ghostMaterials.getOrPut(c) {
            PhysicallyBasedMaterial.create(BlendingMode.FADE).apply {
                setBaseColor(Color4(c.r, c.g, c.b, 1f))
                setEmissiveColor(Color4(c.r * 0.5f, c.g * 0.5f, c.b * 0.5f, 1f))
                setRoughness(0.6f)
                setMetallic(0f)
                setOpacity(CUT_GHOST_OPACITY)
            }
        }

    /** See-through wireframe: needs a blending mode other than the default OPAQUE for opacity to apply. */
    private fun wire(color: Color4, opacity: Float): PhysicallyBasedMaterial =
        PhysicallyBasedMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(color)
            setEmissiveColor(color)
            setOpacity(opacity)
            setPolygonFillMode(PolygonFillMode.LINE)
        }

    // ---------------------------------------------------------------- plate boundaries

    /** The boundary dots to trace on the surface (from [com.munimtech.quakesphere.geo.Plates.dots]). */
    fun setPlates(dots: List<BoundaryDot>) {
        plateDots = dots
        layoutPlates()
    }

    /** Shows or hides the plate boundaries (side-panel switch, debug command `plates`). */
    fun setPlatesVisible(on: Boolean) {
        platesWanted = on
        plateRoot.enabled = on && plateLayers.isNotEmpty()
    }

    /** True when boundaries are loaded and drawn (instanced mode only). */
    val platesDrawn: Boolean get() = plateLayers.isNotEmpty()

    private fun plateDotsDrawn(): Int = plateLayers.sumOf { it.size }

    /**
     * Builds the two boundary batches in instanced mode (a few thousand dots, two draw calls); in entity mode
     * removes them, since one entity per boundary dot would be far over PICO's budget. Any failure leaves the
     * globe without boundaries and the rest of the scene untouched.
     */
    private fun layoutPlates() {
        for (l in plateLayers) {
            try {
                l.destroy()
            } catch (t: Throwable) {
                Log.w(TAG, "could not remove a plate batch", t)
                try {
                    l.entity.enabled = false
                } catch (t2: Throwable) {
                    Log.w(TAG, "could not hide a plate batch", t2)
                }
            }
        }
        plateLayers = emptyList()
        if (!instanced || plateDots.isEmpty()) {
            plateRoot.enabled = false
            return
        }
        try {
            val other = InstancedDots("plates-boundary", unitMesh(), plateMaterial, plateRoot)
            val sub = InstancedDots("plates-subduction", unitMesh(), subductionMaterial, plateRoot)
            plateLayers = listOf(other, sub)
            val k = PLATE_DOT_R / UNIT_R
            val size = Vector3(k, k, k)
            val r = R.toDouble() * PLATE_LIFT
            plateDots.forEachIndexed { i, d ->
                val p = GlobeMath.position(d.lat, d.lon, 0.0, r, 1.0)
                val t = Transform(Vector3(p[0].toFloat(), p[1].toFloat(), p[2].toFloat()), NO_TURN, size)
                (if (d.subduction) sub else other).put("p$i", t)
            }
            plateRoot.enabled = platesWanted
            Log.i(TAG, "plate boundaries: ${plateDots.size} dots (${plateDots.count { it.subduction }} subduction)")
        } catch (t: Throwable) {
            Log.w(TAG, "plate boundaries unavailable", t)
            plateRoot.enabled = false
        }
    }

    // ---------------------------------------------------------------- tap targets (instanced mode)

    /** Call once per UI frame: re-aims the tap targets when what is on show has changed (throttled). */
    fun frame() {
        if (!instanced || !pickDirty) return
        val now = System.nanoTime()
        if (now - lastPickNs < PICK_REFRESH_NS) return
        lastPickNs = now
        pickDirty = false
        try {
            refreshPicks()
        } catch (t: Throwable) {
            Log.w(TAG, "could not place tap targets", t)
        }
    }

    /** Puts the pool of invisible colliders on the dots on show: inside the open cut first, then the largest. */
    private fun refreshPicks() {
        val set = if (liveMode) liveSet else catalogSet
        val chosen = RenderPlan.pickTargets(set.shown, set.inCut, set.mags, RenderPlan.PICK_POOL)
        while (pickers.size < chosen.size) {
            val e = Entity()
            e.setName("pick-free")
            e.components.set(CollisionComponent(collisionShape = listOf(shapeFor(1)), physicsMaterial = physics))
            e.components.set(InteractableComponent())
            e.components.set(HoverEffectComponent())
            place(e, Vector3(0f, 0f, 0f))
            pickRoot.addChild(e)
            pickers += e
            pickerKeys += 1
        }
        for (k in pickers.indices) {
            val e = pickers[k]
            if (k < chosen.size) {
                val i = chosen[k]
                val q = set.quakes[i]
                e.setName(set.id(i))
                val key = sizeKey((GlobeMath.markerRadiusFraction(q.mag) * R).toFloat() * set.scaleOf(i))
                if (pickerKeys[k] != key) {
                    e.components.set(CollisionComponent(collisionShape = listOf(shapeFor(key)), physicsMaterial = physics))
                    pickerKeys[k] = key
                }
                place(e, markerPosition(q))
                e.enabled = true
            } else if (e.selfEnabled) {
                e.setName("pick-free")
                e.enabled = false
            }
        }
    }

    private fun hidePickers() {
        pickers.forEach {
            it.setName("pick-free")
            it.enabled = false
        }
    }

    // ---------------------------------------------------------------- floating label

    /**
     * Gives the label entity its 2D panel (built by the UI with attachmentPanelComponent) and makes it turn
     * to face the viewer. Safe to call once; failures leave the app working without the label.
     */
    fun attachLabel(panel: AttachmentPanelComponent) {
        try {
            label.components.set(panel)
            label.components.set(
                LookAtComponent().apply {
                    setViewerAsTarget()
                    alignLocalUpToWorldUp = true
                    lookAtForwardDirection = LookAtForwardDirection.POSITIVE_Z
                }
            )
            labelAttached = true
            selected?.let { showHalo(it) }
        } catch (t: Throwable) {
            Log.w(TAG, "floating label unavailable", t)
            labelAttached = false
        }
    }

    // ---------------------------------------------------------------- sound

    /**
     * Writes the synthesised depth tones to the cache and loads them as audio resources. Any failure
     * (missing codec, emulator without audio) just leaves the replay silent.
     */
    fun loadSound(context: Context) {
        try {
            val dir = File(context.cacheDir, "tones").apply { mkdirs() }
            for (b in 0 until Tones.BANDS) {
                val f = File(dir, "band_$b.wav")
                if (!f.exists() || f.length() <= 44L) f.writeBytes(Tones.wav(Tones.pluck(Tones.bandHz(b))))
                tones[b] = AudioResource.load("quake-band-$b", Uri.fromFile(f), context)
            }
            soundReady = true
        } catch (t: Throwable) {
            Log.w(TAG, "replay sound unavailable", t)
            soundReady = false
        }
    }

    /** Plays [q]'s depth tone from the quake's own position on the globe (spatial audio). */
    fun playQuake(q: Quake) {
        if (!soundReady) return
        val res = tones[Tones.band(q.depthKm)] ?: return
        try {
            val e = emitters[nextEmitter]
            nextEmitter = (nextEmitter + 1) % emitters.size
            e.components.set(ObjectAudioComponent(volume = Tones.volume(q.mag)))
            place(e, markerPosition(q))
            e.playAudio(res)
        } catch (t: Throwable) {
            Log.w(TAG, "could not play a replay tone; muting the replay", t)
            soundReady = false
        }
    }

    // ---------------------------------------------------------------- updates

    fun setLiveMode(liveMode: Boolean) {
        this.liveMode = liveMode
        catalogRoot.enabled = !liveMode
        liveRoot.enabled = liveMode
        pickDirty = true
        clearSelection()
    }

    /** Shows catalogue quakes with magnitude >= [minMag] that happened at or before [cursorMillis]. */
    fun applyCatalogFilter(minMag: Double, cursorMillis: Long) {
        if (catalogSet.applyVisibility { q -> q.mag >= minMag && q.timeMillis <= cursorMillis }) pickDirty = true
    }

    fun applyLiveFilter(minMag: Double) {
        if (liveSet.applyVisibility { q -> q.mag >= minMag }) pickDirty = true
    }

    fun visibleCatalogCount(): Int = catalogSet.shown.count { it }

    fun applyExaggeration(k: Double) {
        exaggeration = k
        val f = GlobeMath.radiusFraction(GlobeMath.D660_KM, k).toFloat()
        place(shell660, Vector3(0f, 0f, 0f), scale = f)
        placeMarkers()
        selected?.let { showHalo(it) }
        layoutCut()
    }

    fun setRotation(yaw: Double, pitch: Double) {
        this.yaw = yaw
        this.pitch = pitch
        placeRoot()
    }

    /** Two-hand pinch scale of the whole globe (markers, shells and cut), clamped to a sensible range. */
    fun setGlobeScale(s: Float) {
        globeScale = s.coerceIn(0.5f, 1.6f)
        placeRoot()
    }

    fun currentScale(): Float = globeScale

    private fun placeRoot() {
        val q = GlobeMath.quaternion(yaw, pitch)
        place(root, GLOBE_CENTER, scale = globeScale, rotation = Quat(q[0].toFloat(), q[1].toFloat(), q[2].toFloat(), q[3].toFloat()))
    }

    /** Puts every marker at its (stretched) depth, larger when it lies inside the open cut, faded when outside. */
    private fun placeMarkers() {
        try {
            for (s in sets) s.placeAll()
        } catch (t: Throwable) {
            if (!instanced) throw t
            // An instance update failed: fall back to entities and place them.
            Log.w(TAG, "instance update failed; drawing one entity per quake", t)
            setInstanced(false)
        }
        pickDirty = true
    }

    private fun cutMask(quakes: List<Quake>): BooleanArray =
        SectionMath.mask(
            cut,
            DoubleArray(quakes.size) { quakes[it].lat },
            DoubleArray(quakes.size) { quakes[it].lon },
        )

    /** Swaps a marker between its normal and faded material; false (and ghosts off for good) on failure. */
    private fun setLook(e: ModelEntity, q: Quake, ghost: Boolean): Boolean {
        val c = DepthClass.of(q.depthKm)
        return try {
            val model = e.components[ModelComponent::class.java]
            if (model == null || model.materials.size == 0) {
                Log.w(TAG, "marker has no model materials; cut ghosts off")
                ghostsWork = false
                false
            } else {
                model.materials[0] = if (ghost) ghostFor(c) else materialFor(c)
                true
            }
        } catch (t: Throwable) {
            Log.w(TAG, "could not swap a marker material; cut ghosts off", t)
            ghostsWork = false
            false
        }
    }

    // ---------------------------------------------------------------- cross-section cut

    /** Outlines [s] on the globe, enlarges the quakes inside it and fades the rest (or undoes all when null). */
    fun setCut(s: CrossSection?) {
        cut = s
        cutRoot.enabled = s != null
        for (set in sets) set.inCut = cutMask(set.quakes)
        layoutCut()
        placeMarkers()
        selected?.let { showHalo(it) }
    }

    /** Lays out the cut outline: one instanced batch when instancing works, else one small entity per dot. */
    private fun layoutCut() {
        val s = cut ?: return
        val pts = ArrayList<Vector3>(CUT_DOTS)
        fun put(lat: Double, lon: Double, depthKm: Double) {
            val p = GlobeMath.position(lat, lon, depthKm, R.toDouble(), exaggeration)
            pts += Vector3(p[0].toFloat(), p[1].toFloat(), p[2].toFloat())
        }
        for (i in 0 until CUT_ARC_DOTS) {
            val ll = SectionMath.pointAt(s, i / (CUT_ARC_DOTS - 1.0))
            put(ll.lat, ll.lon, 0.0)
            put(ll.lat, ll.lon, CUT_FLOOR_KM)
        }
        for (i in 0 until CUT_POST_DOTS) {
            val d = CUT_FLOOR_KM * (i + 0.5) / CUT_POST_DOTS
            put(s.a.lat, s.a.lon, d)
            put(s.b.lat, s.b.lon, d)
        }
        if (instanced) {
            try {
                val layer = cutLayer ?: InstancedDots("dots-cut", unitMesh(), cutMaterial, cutRoot).also { cutLayer = it }
                val k = CUT_DOT_R / UNIT_R
                pts.forEachIndexed { i, p -> layer.put("c$i", Transform(p, NO_TURN, Vector3(k, k, k))) }
                cutDots.forEach { it.enabled = false }
                return
            } catch (t: Throwable) {
                Log.w(TAG, "instanced cut outline unavailable; using one entity per dot", t)
            }
        }
        try {
            cutLayer?.clear()
        } catch (t: Throwable) {
            cutLayer?.entity?.enabled = false
        }
        if (cutDots.isEmpty()) {
            val mesh = MeshResource.createSphere(CUT_DOT_R)
            repeat(CUT_DOTS) { i ->
                val d = ModelEntity(mesh, cutMaterial)
                d.setName("cut:$i")
                cutRoot.addChild(d)
                cutDots += d
            }
        }
        pts.forEachIndexed { i, p ->
            cutDots[i].enabled = true
            place(cutDots[i], p)
        }
    }

    // ---------------------------------------------------------------- selection

    /** Resolves a tapped entity (a dot in entity mode, a tap target in instanced mode) to its quake. */
    fun quakeOf(e: Entity): Quake? {
        val n = e.getName()
        val idx = n.substringAfter(':', "").toIntOrNull() ?: return null
        return when {
            n.startsWith(CATALOG_PREFIX) -> catalogSet.quakes.getOrNull(idx)
            n.startsWith(LIVE_PREFIX) -> liveSet.quakes.getOrNull(idx)
            else -> null
        }
    }

    fun select(q: Quake) {
        selected = q
        showHalo(q)
    }

    /** Selects the catalogue quake with this USGS id (used by the debug/test hook). */
    fun selectById(id: String): Quake? {
        val q = catalogSet.quakes.firstOrNull { it.id == id } ?: liveSet.quakes.firstOrNull { it.id == id } ?: return null
        select(q)
        return q
    }

    fun clearSelection() {
        selected = null
        halo.enabled = false
        label.enabled = false
    }

    private fun showHalo(q: Quake) {
        // A quake inside the open cut is drawn larger; its halo grows with it.
        val idx = catalogSet.quakes.indexOf(q)
        val k = if (idx >= 0) catalogSet.scaleOf(idx) else liveSet.scaleOf(liveSet.quakes.indexOf(q).coerceAtLeast(0))
        val r = (GlobeMath.markerRadiusFraction(q.mag) * R).toFloat() * k
        place(halo, markerPosition(q), scale = r * 2.6f + 0.006f)
        halo.enabled = true
        if (labelAttached) {
            val p = GlobeMath.labelPosition(q.lat, q.lon, R.toDouble())
            place(label, Vector3(p[0].toFloat(), p[1].toFloat(), p[2].toFloat()))
            label.enabled = true
        }
    }

    private fun markerPosition(q: Quake): Vector3 {
        val p = GlobeMath.position(q.lat, q.lon, q.depthKm, R.toDouble(), exaggeration)
        return Vector3(p[0].toFloat(), p[1].toFloat(), p[2].toFloat())
    }

    private fun place(e: Entity, position: Vector3, scale: Float = 1f, rotation: Quat? = null) {
        val s = Vector3(scale, scale, scale)
        val t = e.components[TransformComponent::class.java]
        if (t != null) {
            t.setPosition(position)
            t.setScaleVector(s)
            if (rotation != null) t.setQuaternion(rotation)
        } else {
            e.components.set(TransformComponent(position, rotation ?: NO_TURN, s))
        }
    }
}
