// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.geo

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A point on the Earth's surface in degrees. */
data class LatLon(val lat: Double, val lon: Double)

/**
 * A vertical slice through the Earth under the great-circle segment from [a] to [b]. Earthquakes within
 * [halfWidthKm] of the segment (measured along the surface) are projected onto it. This is the classic
 * seismologist's cross-section, where a sinking plate shows up as a dipping line of quakes (a
 * Wadati-Benioff zone).
 */
data class CrossSection(
    val name: String,
    val a: LatLon,
    val b: LatLon,
    val halfWidthKm: Double = 150.0,
)

/** One quake projected onto a section: distance from the start, signed distance off the line, depth. */
data class SectionPoint(val alongKm: Double, val crossKm: Double, val depthKm: Double, val index: Int)

/**
 * Straight-line fit of depth against distance for the quakes deeper than a cut-off (default 70 km).
 * [dipDeg] is the average dip of the sinking plate, at true scale (no exaggeration).
 * [slope] > 0 means the plate deepens towards the section's end point b.
 */
data class DipFit(val n: Int, val slope: Double, val interceptKm: Double, val dipDeg: Double, val r2: Double)

/** Pure geometry for cross-sections; free of Android and SDK types so it is unit tested on the JVM. */
object SectionMath {
    const val R_KM = GlobeMath.EARTH_RADIUS_KM

    fun unit(p: LatLon): DoubleArray {
        val phi = Math.toRadians(p.lat)
        val lam = Math.toRadians(p.lon)
        return doubleArrayOf(cos(phi) * cos(lam), cos(phi) * sin(lam), sin(phi))
    }

    fun toLatLon(v: DoubleArray): LatLon {
        val n = norm(v)
        return LatLon(Math.toDegrees(asin((v[2] / n).coerceIn(-1.0, 1.0))), Math.toDegrees(atan2(v[1], v[0])))
    }

    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )

    private fun norm(a: DoubleArray) = sqrt(dot(a, a))

    private fun scaled(a: DoubleArray, k: Double) = doubleArrayOf(a[0] * k, a[1] * k, a[2] * k)

    /** Great-circle distance in km. */
    fun distanceKm(p: LatLon, q: LatLon): Double {
        val u = unit(p)
        val v = unit(q)
        return atan2(norm(cross(u, v)), dot(u, v)) * R_KM
    }

    fun lengthKm(s: CrossSection): Double = distanceKm(s.a, s.b)

    /** Unit normal of the section's great circle (a x b, normalised), or null if a and b coincide or are antipodal. */
    private fun pole(s: CrossSection): DoubleArray? {
        val n = cross(unit(s.a), unit(s.b))
        val len = norm(n)
        return if (len < 1e-9) null else scaled(n, 1.0 / len)
    }

    /**
     * Projects a surface point onto the section's great circle. Returns (alongKm, crossKm): the distance
     * from a along the circle (positive towards b) and the signed distance off it (positive to the left
     * when walking from a to b).
     */
    fun project(s: CrossSection, lat: Double, lon: Double): DoubleArray? {
        val n = pole(s) ?: return null
        val a = unit(s.a)
        val p = unit(LatLon(lat, lon))
        val sinX = dot(p, n).coerceIn(-1.0, 1.0)
        val q = doubleArrayOf(p[0] - n[0] * sinX, p[1] - n[1] * sinX, p[2] - n[2] * sinX)
        val qn = norm(q)
        if (qn < 1e-12) return null // at the pole of the circle: no meaningful projection
        val along = atan2(dot(cross(a, q), n) / qn, dot(a, q) / qn)
        return doubleArrayOf(along * R_KM, asin(sinX) * R_KM)
    }

    /** The quakes inside the slice, as section points, in input order. */
    fun select(s: CrossSection, lats: DoubleArray, lons: DoubleArray, depths: DoubleArray): List<SectionPoint> {
        val len = lengthKm(s)
        val out = ArrayList<SectionPoint>()
        for (i in lats.indices) {
            val pr = project(s, lats[i], lons[i]) ?: continue
            if (abs(pr[1]) <= s.halfWidthKm && pr[0] >= 0.0 && pr[0] <= len) {
                out += SectionPoint(pr[0], pr[1], depths[i], i)
            }
        }
        return out
    }

    /**
     * One flag per point: true when it lies inside the slice, by the same rule as [select] (depth plays no
     * part in it). Used to make the slice's quakes stand out on the globe. A null section marks nothing.
     */
    fun mask(s: CrossSection?, lats: DoubleArray, lons: DoubleArray): BooleanArray {
        val out = BooleanArray(lats.size)
        if (s == null) return out
        for (p in select(s, lats, lons, DoubleArray(lats.size))) out[p.index] = true
        return out
    }

    /** Least-squares line depth = intercept + slope * along over points at or below [minDepthKm]; null if fewer than [minCount]. */
    fun fitDip(points: List<SectionPoint>, minDepthKm: Double = 70.0, minCount: Int = 8): DipFit? {
        val pts = points.filter { it.depthKm >= minDepthKm }
        val n = pts.size
        if (n < minCount) return null
        val mx = pts.sumOf { it.alongKm } / n
        val my = pts.sumOf { it.depthKm } / n
        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        for (p in pts) {
            val dx = p.alongKm - mx
            val dy = p.depthKm - my
            sxx += dx * dx
            sxy += dx * dy
            syy += dy * dy
        }
        if (sxx < 1e-9) return null
        val slope = sxy / sxx
        val r2 = if (syy < 1e-12) 1.0 else (sxy * sxy) / (sxx * syy)
        return DipFit(n, slope, my - slope * mx, Math.toDegrees(atan(abs(slope))), r2)
    }

    /** The point a fraction [t] (0 = a, 1 = b) of the way along the section. */
    fun pointAt(s: CrossSection, t: Double): LatLon {
        val a = unit(s.a)
        val n = pole(s) ?: return s.a
        val theta = lengthKm(s) / R_KM * t
        val tangent = cross(n, a) // unit, perpendicular to a, pointing towards b
        return toLatLon(
            doubleArrayOf(
                a[0] * cos(theta) + tangent[0] * sin(theta),
                a[1] * cos(theta) + tangent[1] * sin(theta),
                a[2] * cos(theta) + tangent[2] * sin(theta),
            )
        )
    }

    /** Destination from [p] after [distKm] along initial [bearingDeg] (clockwise from north). */
    fun destination(p: LatLon, bearingDeg: Double, distKm: Double): LatLon {
        val d = distKm / R_KM
        val br = Math.toRadians(bearingDeg)
        val phi1 = Math.toRadians(p.lat)
        val lam1 = Math.toRadians(p.lon)
        val phi2 = asin(sin(phi1) * cos(d) + cos(phi1) * sin(d) * cos(br))
        val lam2 = lam1 + atan2(sin(br) * sin(d) * cos(phi1), cos(d) - sin(phi1) * sin(phi2))
        var lon = Math.toDegrees(lam2)
        lon = ((lon + 540.0) % 360.0) - 180.0
        return LatLon(Math.toDegrees(phi2), lon)
    }

    /** Initial bearing from [p] to [q], degrees clockwise from north in [0, 360). */
    fun bearingDeg(p: LatLon, q: LatLon): Double {
        val phi1 = Math.toRadians(p.lat)
        val phi2 = Math.toRadians(q.lat)
        val dl = Math.toRadians(q.lon - p.lon)
        val y = sin(dl) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** A section of [lengthKm] centred on [center] along [azimuthDeg]. */
    fun around(name: String, center: LatLon, azimuthDeg: Double, lengthKm: Double = 1400.0, halfWidthKm: Double = 150.0) =
        CrossSection(
            name,
            destination(center, azimuthDeg + 180.0, lengthKm / 2),
            destination(center, azimuthDeg, lengthKm / 2),
            halfWidthKm,
        )

    /**
     * A section through two chosen points, extended by [extendFrac] of their distance at each end so both
     * stay inside the plot. Falls back to an east-west section if the points (nearly) coincide.
     */
    fun through(name: String, p: LatLon, q: LatLon, extendFrac: Double = 0.25, halfWidthKm: Double = 150.0): CrossSection {
        val d = distanceKm(p, q)
        if (d < 50.0) return around(name, p, 90.0, halfWidthKm = halfWidthKm)
        val ext = d * extendFrac
        return CrossSection(
            name,
            destination(p, bearingDeg(p, q) + 180.0, ext),
            destination(q, bearingDeg(q, p) + 180.0, ext),
            halfWidthKm,
        )
    }

    /** 8-point compass name for a bearing. */
    fun compass(bearing: Double): String {
        val names = listOf("north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest")
        val i = (((bearing % 360.0) + 360.0) % 360.0 / 45.0 + 0.5).toInt() % 8
        return names[i]
    }

    /** Direction the fitted plate deepens towards, as a compass word, measured at the section's middle. */
    fun dipDirection(s: CrossSection, fit: DipFit): String {
        val mid = pointAt(s, 0.5)
        val towardsB = bearingDeg(mid, s.b)
        return compass(if (fit.slope >= 0) towardsB else towardsB + 180.0)
    }
}

/** Ready-made slices across the best-known sinking plates, from the ocean trench into the slab. */
object Sections {
    val presets = listOf(
        CrossSection("Tonga-Fiji", LatLon(-20.5, -171.5), LatLon(-17.5, 176.5)),
        CrossSection("Japan-Kurils", LatLon(38.5, 144.5), LatLon(44.5, 128.0)),
        CrossSection("Andes", LatLon(-22.5, -72.5), LatLon(-25.0, -61.0)),
        // Indonesia: due north across the Sunda slab under Flores; 400 km wide because its deep M6+ quakes spread along the arc.
        CrossSection("Indonesia", LatLon(-11.0, 120.75), LatLon(-4.0, 120.75), halfWidthKm = 400.0),
        CrossSection("Hindu Kush", LatLon(34.0, 69.0), LatLon(39.0, 72.5)),
    )

    fun named(name: String): CrossSection? = presets.firstOrNull { it.name.equals(name, ignoreCase = true) }
}
