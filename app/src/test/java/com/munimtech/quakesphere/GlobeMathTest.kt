// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.geo.DepthClass
import com.munimtech.quakesphere.geo.GlobeMath
import com.munimtech.quakesphere.geo.SlabTours
import kotlin.math.PI
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobeMathTest {
    private fun norm(p: DoubleArray) = sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2])

    @Test
    fun surfacePointsLieOnTheGlobe() {
        for (lat in listOf(-80.0, -10.0, 0.0, 45.0, 89.0)) for (lon in listOf(-179.0, -60.0, 0.0, 90.0, 170.0)) {
            assertEquals(0.3, norm(GlobeMath.position(lat, lon, 0.0, 0.3, 3.0)), 1e-12)
        }
    }

    @Test
    fun axesFollowTheDocumentedFrame() {
        val p0 = GlobeMath.position(0.0, 0.0, 0.0, 1.0, 1.0)
        assertEquals(1.0, p0[2], 1e-12) // lon 0 faces the viewer (+Z)
        val pE = GlobeMath.position(0.0, 90.0, 0.0, 1.0, 1.0)
        assertEquals(1.0, pE[0], 1e-12) // 90 E is +X
        val pN = GlobeMath.position(90.0, 0.0, 0.0, 1.0, 1.0)
        assertEquals(1.0, pN[1], 1e-12) // north pole is +Y
    }

    @Test
    fun depthMovesInwardLinearlyAndIsClamped() {
        assertEquals(1.0 - 700.0 / 6371.0, GlobeMath.radiusFraction(700.0, 1.0), 1e-12)
        assertEquals(1.0 - 3 * 700.0 / 6371.0, GlobeMath.radiusFraction(700.0, 3.0), 1e-12)
        assertEquals(GlobeMath.MIN_RADIUS_FRACTION, GlobeMath.radiusFraction(6000.0, 5.0), 0.0)
        assertTrue(GlobeMath.radiusFraction(100.0, 2.0) > GlobeMath.radiusFraction(600.0, 2.0))
    }

    @Test
    fun tourAnglesBringTheRegionToTheFront() {
        for (t in SlabTours.all) {
            val p = GlobeMath.position(t.lat, t.lon, 0.0, 1.0, 1.0)
            val r = GlobeMath.rotate(p, GlobeMath.yawToFace(t.lon), GlobeMath.pitchToFace(t.lat))
            assertEquals(t.name, 0.0, r[0], 1e-9)
            assertEquals(t.name, 0.0, r[1], 1e-9)
            assertEquals(t.name, 1.0, r[2], 1e-9)
        }
    }

    @Test
    fun quaternionMatchesRotate() {
        val p = doubleArrayOf(0.2, -0.5, 0.7)
        for (yaw in listOf(-2.0, 0.3, 1.9)) for (pitch in listOf(-0.8, 0.0, 0.6)) {
            val q = GlobeMath.quaternion(yaw, pitch)
            val expected = GlobeMath.rotate(p, yaw, pitch)
            val got = rotateByQuat(q, p)
            for (i in 0..2) assertEquals(expected[i], got[i], 1e-9)
            assertEquals(1.0, q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3], 1e-12)
        }
    }

    /** v' = q v q* for a unit quaternion (x, y, z, w). */
    private fun rotateByQuat(q: DoubleArray, v: DoubleArray): DoubleArray {
        val (x, y, z, w) = listOf(q[0], q[1], q[2], q[3])
        // t = 2 * cross(q.xyz, v); v' = v + w * t + cross(q.xyz, t)
        val tx = 2 * (y * v[2] - z * v[1])
        val ty = 2 * (z * v[0] - x * v[2])
        val tz = 2 * (x * v[1] - y * v[0])
        return doubleArrayOf(
            v[0] + w * tx + (y * tz - z * ty),
            v[1] + w * ty + (z * tx - x * tz),
            v[2] + w * tz + (x * ty - y * tx),
        )
    }

    @Test
    fun shortestDeltaWraps() {
        assertEquals(0.2, GlobeMath.shortestDelta(PI - 0.1, -PI + 0.1), 1e-9)
        assertEquals(-0.2, GlobeMath.shortestDelta(-PI + 0.1, PI - 0.1), 1e-9)
        assertEquals(0.5, GlobeMath.shortestDelta(0.0, 0.5), 1e-12)
        assertTrue(kotlin.math.abs(GlobeMath.shortestDelta(0.0, 2 * PI)) < 1e-12)
    }

    @Test
    fun markerSizeGrowsWithMagnitudeWithinBounds() {
        val sizes = listOf(2.5, 5.0, 6.0, 7.0, 8.0, 9.5).map { GlobeMath.markerRadiusFraction(it) }
        for (i in 1 until sizes.size) assertTrue(sizes[i] >= sizes[i - 1])
        assertTrue(sizes.first() >= 0.0035 && sizes.last() <= 0.04)
    }

    @Test
    fun depthClassesUseStandardCutoffs() {
        assertEquals(DepthClass.SHALLOW, DepthClass.of(0.0))
        assertEquals(DepthClass.SHALLOW, DepthClass.of(69.9))
        assertEquals(DepthClass.INTERMEDIATE, DepthClass.of(70.0))
        assertEquals(DepthClass.INTERMEDIATE, DepthClass.of(299.0))
        assertEquals(DepthClass.DEEP, DepthClass.of(300.0))
        assertEquals(DepthClass.DEEP, DepthClass.of(690.0))
    }

    @Test
    fun labelSitsOutsideTheSurfaceAboveItsQuake() {
        val r = 0.25
        for ((lat, lon) in listOf(38.3 to 142.4, -20.0 to -178.0, 0.0 to 0.0, 89.0 to 10.0)) {
            val label = GlobeMath.labelPosition(lat, lon, r)
            val surface = GlobeMath.position(lat, lon, 0.0, r, 1.0)
            assertEquals(r * 1.16, norm(label), 1e-12)
            // Same direction from the centre as the epicentre: the label points straight down at it.
            val cos = (label[0] * surface[0] + label[1] * surface[1] + label[2] * surface[2]) / (norm(label) * norm(surface))
            assertEquals(1.0, cos, 1e-12)
        }
    }
}
