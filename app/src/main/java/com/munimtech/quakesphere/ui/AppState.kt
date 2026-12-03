// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.Quake
import com.munimtech.quakesphere.geo.CrossSection
import com.munimtech.quakesphere.geo.GlobeMath
import com.munimtech.quakesphere.geo.LatLon
import com.munimtech.quakesphere.geo.PlateBoundary
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.geo.SlabTour
import com.munimtech.quakesphere.tour.TourPlayer
import com.munimtech.quakesphere.tour.TourStep

/**
 * All app state. Fields shown in the UI are Compose state; the per-frame animation fields
 * (yaw, pitch, replay position) are plain vars so the 30 Hz loop does not recompose the panels.
 */
class AppState(val catalog: Catalog) {
    // ---- shown in the UI
    var selected by mutableStateOf<Quake?>(null)
    var minMag by mutableStateOf(6.3f)
    var liveMinMag by mutableStateOf(4.0f)
    var exaggeration by mutableStateOf(3.0f)
    var autoSpin by mutableStateOf(true)
    var playing by mutableStateOf(false)
    var replayYear by mutableStateOf(yearOf(catalog.endMillis))
    var liveMode by mutableStateOf(false)
    var liveCatalog by mutableStateOf<Catalog?>(null)
    var liveStatus by mutableStateOf("")
    var tour by mutableStateOf<SlabTour?>(null)
    var visibleCount by mutableStateOf(0)

    /** Replay sound: each M7+ quake plays a tone from its place on the globe, pitched by depth. */
    var soundOn by mutableStateOf(true)

    /** Tectonic plate boundaries (PB2002), loaded once at start; empty when the bundled file is missing. */
    var plates: List<PlateBoundary> = emptyList()

    /** Whether the plate boundaries are traced on the globe. */
    var platesOn by mutableStateOf(true)

    /** Cut mode: the next two quakes the user taps define a cross-section through them. */
    var cutMode by mutableStateOf(false)
    var cutFirst by mutableStateOf<Quake?>(null)

    // ---- guided tour (the player is plain; what the panels show is Compose state)
    var guide: TourPlayer? = null
    var guideStep by mutableStateOf<TourStep?>(null)
    var guideIndex by mutableStateOf(0)
    var guideSize by mutableStateOf(0)
    var guideProgress by mutableStateOf(0f)

    // ---- animation (not Compose state)
    var yaw = 0.0
    var pitch = 0.35
    private var targetYaw: Double? = null
    private var targetPitch: Double? = null

    /** Replay position in [0, 1] across the catalogue's time span; 1 = everything shown. */
    var replay = 1.0

    /** Seconds a full replay of the catalogue takes at 1x. */
    val replaySeconds = 45.0

    fun cursorMillis(): Long {
        val span = (catalog.endMillis - catalog.startMillis).coerceAtLeast(1L)
        return catalog.startMillis + (span * replay).toLong()
    }

    fun startReplay() {
        replay = 0.0
        playing = true
        selected = null
    }

    fun goTo(t: SlabTour) {
        tour = t
        autoSpin = false
        targetYaw = GlobeMath.yawToFace(t.lon)
        targetPitch = GlobeMath.pitchToFace(t.lat)
    }

    fun faceQuake(q: Quake) {
        autoSpin = false
        targetYaw = GlobeMath.yawToFace(q.lon)
        targetPitch = GlobeMath.pitchToFace(q.lat)
    }

    fun facePoint(p: LatLon) {
        autoSpin = false
        targetYaw = GlobeMath.yawToFace(p.lon)
        targetPitch = GlobeMath.pitchToFace(p.lat)
    }

    /** Turns the globe so the middle of [s] faces the viewer. */
    fun faceSection(s: CrossSection) = facePoint(SectionMath.pointAt(s, 0.5))

    fun userDrag(dx: Float, dy: Float) {
        autoSpin = false
        targetYaw = null
        targetPitch = null
        tour = null
        yaw += dx * DRAG_RAD_PER_UNIT
        pitch = (pitch - dy * DRAG_RAD_PER_UNIT).coerceIn(-1.3, 1.3)
    }

    /** Advances animation by [dt] seconds. */
    fun tick(dt: Double) {
        if (autoSpin) yaw += SPIN_RAD_PER_S * dt
        targetYaw?.let { t ->
            yaw = GlobeMath.easeAngle(yaw, t, (dt * 3.0).coerceAtMost(1.0))
            if (yaw == t) targetYaw = null
        }
        targetPitch?.let { t ->
            pitch = GlobeMath.easeAngle(pitch, t, (dt * 3.0).coerceAtMost(1.0))
            if (pitch == t) targetPitch = null
        }
        if (playing && !liveMode) {
            replay = (replay + dt / replaySeconds).coerceAtMost(1.0)
            val y = yearOf(cursorMillis())
            if (y != replayYear) replayYear = y
            if (replay >= 1.0) playing = false
        }
        val p = guide?.progress()?.toFloat() ?: 0f
        // About 1% steps: enough for a smooth bar without recomposing the panel 30 times a second.
        if (kotlin.math.abs(guideProgress - p) >= 0.01f || (p == 0f && guideProgress != 0f)) guideProgress = p
    }

    companion object {
        const val SPIN_RAD_PER_S = 0.12

        /**
         * Radians of globe turn per unit of SpatialDragValue.dragAmount. PICO's Welcome Space sample maps a
         * drag of length 360 units to about 18 degrees; we want a livelier ~80 degrees for the same drag.
         */
        const val DRAG_RAD_PER_UNIT = 0.004

        fun yearOf(millis: Long): Int =
            java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC).year
    }
}
