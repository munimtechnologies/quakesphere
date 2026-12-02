// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.scene

import android.content.Context
import android.net.Uri
import android.util.Log
import com.munimtech.quakesphere.audio.Tones
import com.munimtech.quakesphere.data.Quake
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
import com.pico.spatial.core.math.Vector3
import java.io.File
import kotlin.math.roundToInt

/**
 * The 3D content of the volume: a wireframe Earth, a faint shell at the 660 km boundary,
 * one glowing marker per earthquake at its true (or exaggerated) depth, a selection halo with a floating
 * label, the outline of the current cross-section cut, a small pool of positional sound emitters for the
 * replay, and a pedestal the user grabs to turn the globe. While a cut is open, the quakes inside it are
 * drawn larger and every quake outside it fades to a faint ghost, so the sinking plate stands out on the
 * globe itself and not only in the section window. Every method must run on the main thread.
 */
class GlobeScene {
    companion object {
        private const val TAG = "GlobeScene"

        /** Globe radius in metres. */
        const val R = 0.25f
        val GLOBE_CENTER = Vector3(0f, 0.05f, 0f)
        private const val CATALOG_PREFIX = "q:"
        private const val LIVE_PREFIX = "l:"

        /** Dots used to outline a cut: along the surface, along 700 km depth, and down each end. */
        private const val CUT_ARC_DOTS = 36
        private const val CUT_POST_DOTS = 10
        private const val CUT_FLOOR_KM = 700.0

        /** Size of a marker inside the open cut, relative to its normal size. */
        private const val CUT_HIGHLIGHT = 1.8f

        /** Opacity of a marker outside the open cut: still there for context, but out of the way. */
        private const val CUT_GHOST_OPACITY = 0.14f

        /** Sound emitters reused round-robin; more than enough for the replay's at most 3 tones per frame. */
        private const val SOUND_POOL = 8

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

    private val meshCache = HashMap<Int, MeshResource>()
    private val shapeCache = HashMap<Int, ShapeResource>()
    private val physics = PhysicsMaterialResource()
    private val depthMaterials = HashMap<DepthClass, PhysicallyBasedMaterial>()
    private val ghostMaterials = HashMap<DepthClass, PhysicallyBasedMaterial>()

    /** False once swapping a marker's material has failed; the cut then only enlarges, as in v0.5. */
    private var ghostsWork = true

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

    private var catalog: List<Quake> = emptyList()
    private val catalogMarkers = ArrayList<ModelEntity>()
    private var catalogShown = BooleanArray(0)
    private var catalogInCut = BooleanArray(0)
    private var catalogGhost = BooleanArray(0)

    private var live: List<Quake> = emptyList()
    private val liveMarkers = ArrayList<ModelEntity>()
    private var liveShown = BooleanArray(0)
    private var liveInCut = BooleanArray(0)
    private var liveGhost = BooleanArray(0)

    private val cutDots = ArrayList<ModelEntity>()
    private var cut: CrossSection? = null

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

        val cutMesh = MeshResource.createSphere(0.0022f)
        val cutMaterial = PhysicallyBasedMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setEmissiveColor(Color4(0.9f, 0.9f, 0.9f, 1f))
            setOpacity(0.85f)
        }
        repeat(2 * CUT_ARC_DOTS + 2 * CUT_POST_DOTS) { i ->
            val d = ModelEntity(cutMesh, cutMaterial)
            d.setName("cut:$i")
            cutRoot.addChild(d)
            cutDots += d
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

    // ---------------------------------------------------------------- building

    fun setCatalog(quakes: List<Quake>) {
        catalogMarkers.forEach { it.destroy() }
        catalogMarkers.clear()
        catalog = quakes
        quakes.forEachIndexed { i, q -> catalogMarkers += makeMarker(q, CATALOG_PREFIX + i, catalogRoot) }
        catalogShown = BooleanArray(quakes.size) { true }
        catalogInCut = cutMask(quakes)
        catalogGhost = BooleanArray(quakes.size)
        if (cut != null) {
            placeMarkers()
            applyGhosts()
        }
        version++
    }

    fun setLive(quakes: List<Quake>) {
        liveMarkers.forEach { it.destroy() }
        liveMarkers.clear()
        live = quakes
        quakes.forEachIndexed { i, q -> liveMarkers += makeMarker(q, LIVE_PREFIX + i, liveRoot) }
        liveShown = BooleanArray(quakes.size) { true }
        liveInCut = cutMask(quakes)
        liveGhost = BooleanArray(quakes.size)
        if (cut != null) {
            placeMarkers()
            applyGhosts()
        }
        version++
    }

    private fun makeMarker(q: Quake, name: String, parent: Entity): ModelEntity {
        val radius = (GlobeMath.markerRadiusFraction(q.mag) * R).toFloat()
        val key = (radius * 20000f).roundToInt().coerceAtLeast(1)
        val mesh = meshCache.getOrPut(key) { MeshResource.createSphere(key / 20000f) }
        // Colliders are a little larger than the visible dot so small quakes are easy to point at.
        val shape = shapeCache.getOrPut(key) { ShapeResource.createSphere(key / 20000f * 1.8f + 0.004f) }
        val e = ModelEntity(mesh, materialFor(DepthClass.of(q.depthKm)))
        e.setName(name)
        e.components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = physics))
        e.components.set(InteractableComponent())
        // System hover highlight: the dot the user is looking at (eye tracking) or pointing at lights up.
        e.components.set(HoverEffectComponent())
        place(e, markerPosition(q))
        parent.addChild(e)
        return e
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
        catalogRoot.enabled = !liveMode
        liveRoot.enabled = liveMode
        clearSelection()
    }

    /** Shows catalogue quakes with magnitude >= [minMag] that happened at or before [cursorMillis]. */
    fun applyCatalogFilter(minMag: Double, cursorMillis: Long) {
        for (i in catalog.indices) {
            val q = catalog[i]
            val vis = q.mag >= minMag && q.timeMillis <= cursorMillis
            if (vis != catalogShown[i]) {
                catalogMarkers[i].enabled = vis
                catalogShown[i] = vis
            }
        }
    }

    fun applyLiveFilter(minMag: Double) {
        for (i in live.indices) {
            val vis = live[i].mag >= minMag
            if (vis != liveShown[i]) {
                liveMarkers[i].enabled = vis
                liveShown[i] = vis
            }
        }
    }

    fun visibleCatalogCount(): Int = catalogShown.count { it }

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

    /** Puts every marker at its (stretched) depth, larger when it lies inside the open cut. */
    private fun placeMarkers() {
        for (i in catalog.indices) {
            place(catalogMarkers[i], markerPosition(catalog[i]), scale = markerScale(catalogInCut, i))
        }
        for (i in live.indices) {
            place(liveMarkers[i], markerPosition(live[i]), scale = markerScale(liveInCut, i))
        }
    }

    private fun markerScale(inCut: BooleanArray, i: Int): Float =
        if (i < inCut.size && inCut[i]) CUT_HIGHLIGHT else 1f

    private fun cutMask(quakes: List<Quake>): BooleanArray =
        SectionMath.mask(
            cut,
            DoubleArray(quakes.size) { quakes[it].lat },
            DoubleArray(quakes.size) { quakes[it].lon },
        )

    /**
     * Fades every marker outside the open cut and restores the rest (all markers when no cut is open).
     * Only markers whose state changes are touched, so opening the same cut twice costs nothing.
     */
    private fun applyGhosts() {
        if (!ghostsWork) return
        val open = cut != null
        for (i in catalog.indices) {
            val want = open && !(i < catalogInCut.size && catalogInCut[i])
            if (want != catalogGhost[i]) {
                if (!setLook(catalogMarkers[i], catalog[i], want)) return
                catalogGhost[i] = want
            }
        }
        for (i in live.indices) {
            val want = open && !(i < liveInCut.size && liveInCut[i])
            if (want != liveGhost[i]) {
                if (!setLook(liveMarkers[i], live[i], want)) return
                liveGhost[i] = want
            }
        }
    }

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
        catalogInCut = cutMask(catalog)
        liveInCut = cutMask(live)
        layoutCut()
        placeMarkers()
        applyGhosts()
        selected?.let { showHalo(it) }
    }

    private fun layoutCut() {
        val s = cut ?: return
        var k = 0
        fun put(lat: Double, lon: Double, depthKm: Double) {
            val p = GlobeMath.position(lat, lon, depthKm, R.toDouble(), exaggeration)
            place(cutDots[k++], Vector3(p[0].toFloat(), p[1].toFloat(), p[2].toFloat()))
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
    }

    // ---------------------------------------------------------------- selection

    /** Resolves a tapped entity to its quake, or null if it is not a marker. */
    fun quakeOf(e: Entity): Quake? {
        val n = e.getName()
        val idx = n.substringAfter(':', "").toIntOrNull() ?: return null
        return when {
            n.startsWith(CATALOG_PREFIX) -> catalog.getOrNull(idx)
            n.startsWith(LIVE_PREFIX) -> live.getOrNull(idx)
            else -> null
        }
    }

    fun select(q: Quake) {
        selected = q
        showHalo(q)
    }

    /** Selects the catalogue quake with this USGS id (used by the debug/test hook). */
    fun selectById(id: String): Quake? {
        val q = catalog.firstOrNull { it.id == id } ?: live.firstOrNull { it.id == id } ?: return null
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
        val idx = catalog.indexOf(q)
        val k = if (idx >= 0) markerScale(catalogInCut, idx) else markerScale(liveInCut, live.indexOf(q).coerceAtLeast(0))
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
            e.components.set(TransformComponent(position, rotation ?: Quat(0f, 0f, 0f, 1f), s))
        }
    }
}
