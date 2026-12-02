// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.geo.CrossSection
import com.munimtech.quakesphere.geo.LatLon
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.geo.SectionPoint
import com.munimtech.quakesphere.geo.Sections
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SectionMathTest {
    private val r = 6371.0
    private val kmPerDeg = r * PI / 180.0

    /** Equator, 0E to 10E: along-track is longitude, cross-track is latitude (north = left of travel). */
    private val equator = CrossSection("eq", LatLon(0.0, 0.0), LatLon(0.0, 10.0), halfWidthKm = 150.0)

    private fun haversineKm(p: LatLon, q: LatLon): Double {
        val dLat = Math.toRadians(q.lat - p.lat)
        val dLon = Math.toRadians(q.lon - p.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(p.lat)) * cos(Math.toRadians(q.lat)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(sqrt(h))
    }

    @Test
    fun lengthOfTenDegreesOfEquator() {
        assertEquals(10 * kmPerDeg, SectionMath.lengthKm(equator), 1e-6)
    }

    @Test
    fun projectionOnTheEquatorIsLongitudeAndLatitude() {
        val p = SectionMath.project(equator, 1.0, 5.0)!!
        assertEquals(5 * kmPerDeg, p[0], 1e-6)
        assertEquals(1 * kmPerDeg, p[1], 1e-6) // north of an eastward line is on the left: positive
        val q = SectionMath.project(equator, -2.0, 3.0)!!
        assertEquals(3 * kmPerDeg, q[0], 1e-6)
        assertEquals(-2 * kmPerDeg, q[1], 1e-6)
        val a = SectionMath.project(equator, 0.0, 0.0)!!
        assertEquals(0.0, a[0], 1e-9)
    }

    @Test
    fun selectKeepsOnlyQuakesInsideTheSlice() {
        val lats = doubleArrayOf(1.0, -2.0, 0.0, 0.5, 0.0)
        val lons = doubleArrayOf(5.0, 3.0, 12.0, 9.9, -1.0)
        val depths = doubleArrayOf(10.0, 20.0, 30.0, 40.0, 50.0)
        val got = SectionMath.select(equator, lats, lons, depths)
        assertEquals(listOf(0, 3), got.map { it.index })
        assertEquals(40.0, got[1].depthKm, 0.0)
    }

    /**
     * The globe highlight uses the same rule as the section plot. Worked by hand on the equator slice
     * (1 degree = 111.2 km, half-width 150 km, along-track 0 to 10 degrees):
     * (1N, 5E) 111 km off, inside -> true; (2S, 3E) 222 km off -> false; (0, 12E) past the end -> false;
     * (0.5N, 9.9E) 56 km off, inside -> true; (0, 1W) before the start -> false. No section marks nothing.
     */
    @Test
    fun maskMatchesSelectAndNullMarksNothing() {
        val lats = doubleArrayOf(1.0, -2.0, 0.0, 0.5, 0.0)
        val lons = doubleArrayOf(5.0, 3.0, 12.0, 9.9, -1.0)
        assertArrayEquals(booleanArrayOf(true, false, false, true, false), SectionMath.mask(equator, lats, lons))
        assertArrayEquals(BooleanArray(5), SectionMath.mask(null, lats, lons))
        assertEquals(0, SectionMath.mask(equator, DoubleArray(0), DoubleArray(0)).size)
    }

    @Test
    fun lengthAcrossTheDateLineMatchesHaversine() {
        val tonga = Sections.named("Tonga-Fiji")!!
        assertEquals(haversineKm(tonga.a, tonga.b), SectionMath.lengthKm(tonga), 1e-6)
        // The midpoint must lie near the date line, not on the far side of the Earth.
        val mid = SectionMath.pointAt(tonga, 0.5)
        assertTrue("mid lon ${mid.lon}", kotlin.math.abs(mid.lon) > 170.0)
    }

    @Test
    fun presetsAreSensibleLengths() {
        for (s in Sections.presets) {
            val len = SectionMath.lengthKm(s)
            assertTrue("${s.name} $len", len in 400.0..2500.0)
        }
    }

    @Test
    fun fitDipRecoversAFortyFiveDegreeSlab() {
        val pts = (0..9).map { i -> SectionPoint(i * 100.0, 0.0, 20.0 + i * 100.0, i) }
        val fit = SectionMath.fitDip(pts)!!
        assertEquals(9, fit.n) // the 20 km point is shallower than 70 km and left out
        assertEquals(1.0, fit.slope, 1e-9)
        assertEquals(45.0, fit.dipDeg, 1e-9)
        assertEquals(1.0, fit.r2, 1e-9)
        assertEquals("east", SectionMath.dipDirection(equator, fit))
    }

    @Test
    fun fitDipNeedsEnoughDeepQuakes() {
        val few = (1..7).map { i -> SectionPoint(i * 100.0, 0.0, 100.0 + i * 50.0, i) }
        assertNull(SectionMath.fitDip(few))
        val flat = (1..10).map { i -> SectionPoint(100.0, 0.0, 100.0 + i * 50.0, i) } // all at one distance
        assertNull(SectionMath.fitDip(flat))
    }

    @Test
    fun westwardDipIsReportedAsWest() {
        val pts = (1..10).map { i -> SectionPoint(i * 100.0, 0.0, 1200.0 - i * 100.0, i) }
        val fit = SectionMath.fitDip(pts)
        assertNotNull(fit)
        assertEquals("west", SectionMath.dipDirection(equator, fit!!))
    }

    @Test
    fun pointAtAndDestinationAgree() {
        val mid = SectionMath.pointAt(equator, 0.5)
        assertEquals(0.0, mid.lat, 1e-9)
        assertEquals(5.0, mid.lon, 1e-9)
        val d = SectionMath.destination(LatLon(0.0, 0.0), 90.0, 10 * kmPerDeg)
        assertEquals(0.0, d.lat, 1e-9)
        assertEquals(10.0, d.lon, 1e-9)
        val wrap = SectionMath.destination(LatLon(0.0, 175.0), 90.0, 10 * kmPerDeg)
        assertEquals(-175.0, wrap.lon, 1e-9)
    }

    @Test
    fun aroundIsCentredOnItsPoint() {
        val c = LatLon(-20.0, -178.0)
        val s = SectionMath.around("x", c, 60.0, lengthKm = 1000.0)
        assertEquals(1000.0, SectionMath.lengthKm(s), 1e-6)
        val p = SectionMath.project(s, c.lat, c.lon)!!
        assertEquals(500.0, p[0], 1e-6)
        assertEquals(0.0, p[1], 1e-6)
    }

    @Test
    fun throughExtendsBothEnds() {
        val p = LatLon(10.0, 20.0)
        val q = LatLon(14.0, 26.0)
        val d = SectionMath.distanceKm(p, q)
        val s = SectionMath.through("x", p, q, extendFrac = 0.25)
        assertEquals(1.5 * d, SectionMath.lengthKm(s), 1e-3)
        val pp = SectionMath.project(s, p.lat, p.lon)!!
        val qq = SectionMath.project(s, q.lat, q.lon)!!
        assertEquals(0.25 * d, pp[0], 1e-3)
        assertEquals(1.25 * d, qq[0], 1e-3)
        assertEquals(0.0, pp[1], 1e-6)
        // Tapping the same quake twice falls back to an east-west slice through it.
        val same = SectionMath.through("x", p, p)
        assertEquals(0.0, SectionMath.project(same, p.lat, p.lon)!![1], 1e-6)
    }

    @Test
    fun compassNames() {
        assertEquals("north", SectionMath.compass(0.0))
        assertEquals("north", SectionMath.compass(350.0))
        assertEquals("east", SectionMath.compass(100.0))
        assertEquals("southwest", SectionMath.compass(225.0))
        assertEquals("north", SectionMath.compass(-10.0))
    }
}
