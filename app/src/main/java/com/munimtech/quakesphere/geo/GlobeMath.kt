// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.geo

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Geometry of the globe, kept free of SDK types so it can be unit tested on the JVM.
 *
 * Frame: right-handed, +Y up (north pole), +Z towards the viewer at yaw = 0 (longitude 0 faces you),
 * +X to the viewer's right (longitude +90 E).
 */
object GlobeMath {
    const val EARTH_RADIUS_KM = 6371.0

    /** Depth of the 660 km discontinuity, the base of the mantle transition zone. */
    const val D660_KM = 660.0

    /** The deepest a point may be drawn, as a fraction of the globe radius, whatever the exaggeration. */
    const val MIN_RADIUS_FRACTION = 0.12

    /**
     * Radius fraction at which a quake at [depthKm] is drawn. Depth is scaled linearly by
     * [exaggeration] (1 = true scale) and clamped so nothing crosses the centre.
     */
    fun radiusFraction(depthKm: Double, exaggeration: Double): Double =
        (1.0 - exaggeration * depthKm / EARTH_RADIUS_KM).coerceAtLeast(MIN_RADIUS_FRACTION)

    /** Cartesian position (x, y, z) of a point at [latDeg], [lonDeg], [depthKm] on a globe of radius [globeRadius]. */
    fun position(latDeg: Double, lonDeg: Double, depthKm: Double, globeRadius: Double, exaggeration: Double): DoubleArray {
        val r = globeRadius * radiusFraction(depthKm, exaggeration)
        val phi = Math.toRadians(latDeg)
        val lam = Math.toRadians(lonDeg)
        return doubleArrayOf(r * cos(phi) * sin(lam), r * sin(phi), r * cos(phi) * cos(lam))
    }

    /** Yaw (radians, about +Y) that brings longitude [lonDeg] to face the viewer. */
    fun yawToFace(lonDeg: Double): Double = -Math.toRadians(lonDeg)

    /** Pitch (radians, about +X) that brings latitude [latDeg] to the viewer's eye level, after the yaw. */
    fun pitchToFace(latDeg: Double): Double = Math.toRadians(latDeg)

    /** Rotate (x, y, z) about +Y by [yaw], then about +X by [pitch] (right-handed). */
    fun rotate(p: DoubleArray, yaw: Double, pitch: Double): DoubleArray {
        val x1 = p[0] * cos(yaw) + p[2] * sin(yaw)
        val z1 = -p[0] * sin(yaw) + p[2] * cos(yaw)
        val y1 = p[1]
        val y2 = y1 * cos(pitch) - z1 * sin(pitch)
        val z2 = y1 * sin(pitch) + z1 * cos(pitch)
        return doubleArrayOf(x1, y2, z2)
    }

    /** Quaternion (x, y, z, w) for the same rotation as [rotate]: q = qPitch(X) * qYaw(Y). */
    fun quaternion(yaw: Double, pitch: Double): DoubleArray {
        val sy = sin(yaw / 2); val cy = cos(yaw / 2)
        val sp = sin(pitch / 2); val cp = cos(pitch / 2)
        // qPitch = (sp, 0, 0, cp); qYaw = (0, sy, 0, cy); Hamilton product qPitch * qYaw.
        return doubleArrayOf(sp * cy, cp * sy, sp * sy, cp * cy)
    }

    /** Marker radius (in globe-radius units) for magnitude [mag]: ~1.5x per magnitude unit, never invisible. */
    fun markerRadiusFraction(mag: Double): Double = (0.0085 * 1.5.pow(mag - 6.0)).coerceIn(0.0035, 0.04)

    /**
     * Where the floating label of a selected quake goes, in globe-radius units: on the line from the centre
     * through the quake's epicentre, just outside the surface, so it never hides inside the wireframe and
     * points at the quake below it.
     */
    fun labelPosition(latDeg: Double, lonDeg: Double, globeRadius: Double, lift: Double = 0.16): DoubleArray =
        position(latDeg, lonDeg, 0.0, globeRadius * (1.0 + lift), 1.0)

    /** Shortest signed angle from [from] to [to], in (-PI, PI]. */
    fun shortestDelta(from: Double, to: Double): Double {
        var d = (to - from) % (2 * PI)
        if (d > PI) d -= 2 * PI
        if (d <= -PI) d += 2 * PI
        return d
    }

    /** Move [current] toward [target] by a fraction [k] of the shortest angular gap; snaps when close. */
    fun easeAngle(current: Double, target: Double, k: Double): Double {
        val d = shortestDelta(current, target)
        return if (abs(d) < 1e-3) target else current + d * k
    }
}

/** Depth classes used by seismologists; each gets its own colour. */
enum class DepthClass(val label: String, val r: Float, val g: Float, val b: Float, val blurb: String) {
    SHALLOW(
        "Shallow (0-70 km)", 1.0f, 0.42f, 0.18f,
        "In the brittle crust and uppermost mantle, where most destructive earthquakes happen.",
    ),
    INTERMEDIATE(
        "Intermediate (70-300 km)", 1.0f, 0.85f, 0.25f,
        "Inside a sinking plate (a slab), bending and dehydrating as it descends.",
    ),
    DEEP(
        "Deep (300-700 km)", 0.30f, 0.75f, 1.0f,
        "Deep in a slab, near the 660 km boundary; how rock breaks at this pressure is still debated.",
    );

    companion object {
        fun of(depthKm: Double): DepthClass = when {
            depthKm < 70.0 -> SHALLOW
            depthKm < 300.0 -> INTERMEDIATE
            else -> DEEP
        }
    }
}

/** Regions where sinking plates show up clearly as tilted sheets of quakes. */
data class SlabTour(val name: String, val lat: Double, val lon: Double, val blurb: String)

object SlabTours {
    val all = listOf(
        SlabTour(
            "Tonga-Fiji", -20.0, -178.0,
            "The fastest-sinking plate on Earth; its quakes reach almost 700 km down.",
        ),
        SlabTour(
            "Japan-Kurils", 40.0, 143.0,
            "The Pacific plate dives under Japan; look for the sheet dipping west.",
        ),
        SlabTour(
            "Andes", -22.0, -68.0,
            "The Nazca plate under South America, with a deep cluster below Bolivia and Argentina.",
        ),
        SlabTour(
            "Indonesia", -6.0, 118.0,
            "Several slabs meet here; deep quakes line up beneath the Java and Banda seas.",
        ),
        SlabTour(
            "Hindu Kush", 36.5, 70.8,
            "A rare deep nest under a continent, about 200 km down beneath Afghanistan.",
        ),
    )
}
