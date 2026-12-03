// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.geo.LatLon
import com.munimtech.quakesphere.geo.PlateBoundary
import com.munimtech.quakesphere.geo.PlateGeoJson
import com.munimtech.quakesphere.geo.Plates
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatesTest {
    /** One degree of arc on the app's Earth, km. */
    private val kmPerDeg = 6371.0 * PI / 180.0

    /** The shape of PB2002_boundaries.json (fraxen/tectonicplates), with an exact repeat and escaped names. */
    private val fixture = """
        { "type": "FeatureCollection",
        "features": [
        { "type": "Feature", "properties": { "LAYER": "plate boundary", "Name": "AF-AN", "Source": "Mueller et al. [1987]", "PlateA": "AF", "PlateB": "AN", "Type": "" }, "geometry": { "type": "LineString", "coordinates": [ [ -0.437900, -54.851800 ], [ -0.038826, -54.677200 ], [ 0.443182, -54.451200 ] ] } }
        ,
        { "type": "Feature", "properties": { "LAYER": "plate boundary", "Name": "NZ\\SA", "Source": "x", "PlateA": "NZ", "PlateB": "SA", "Type": "subduction" }, "geometry": { "type": "LineString", "coordinates": [ [ -71.5, -30.0 ], [ -71.6, -31.0 ] ] } }
        ,
        { "type": "Feature", "properties": { "LAYER": "plate boundary", "Name": "SU\/AU", "Source": "x", "PlateA": "SU", "PlateB": "AU", "Type": "subduction" }, "geometry": { "type": "LineString", "coordinates": [ [ 105.0, -7.0 ], [ 110.0, -9.0 ] ] } }
        ,
        { "type": "Feature", "properties": { "LAYER": "plate boundary", "Name": "AF-AN", "Source": "Mueller et al. [1987]", "PlateA": "AF", "PlateB": "AN", "Type": "" }, "geometry": { "type": "LineString", "coordinates": [ [ -0.437900, -54.851800 ], [ -0.038826, -54.677200 ], [ 0.443182, -54.451200 ] ] } }
        ,
        { "type": "Feature", "properties": { "LAYER": "plate boundary", "Name": "XX-YY", "Source": "", "PlateA": "XX", "PlateB": "YY", "Type": "" }, "geometry": { "type": "LineString", "coordinates": [ [ 10.0, 10.0 ] ] } }
        ]
        }
    """.trimIndent()

    @Test
    fun parsesFeaturesTypesAndNamesAndDropsRepeats() {
        val b = PlateGeoJson.parse(fixture)
        // The repeated AF-AN line is kept once; the one-point line is dropped.
        assertEquals(3, b.size)
        assertEquals("AF-AN", b[0].name)
        assertEquals("AF", b[0].plateA)
        assertEquals("AN", b[0].plateB)
        assertFalse(b[0].subduction)
        assertEquals(3, b[0].points.size)
        // GeoJSON is [lon, lat].
        assertEquals(-54.8518, b[0].points[0].lat, 1e-9)
        assertEquals(-0.4379, b[0].points[0].lon, 1e-9)
        assertEquals("NZ\\SA", b[1].name)
        assertTrue(b[1].subduction)
        assertEquals("SU/AU", b[2].name)
        assertTrue(b[2].subduction)
    }

    @Test
    fun emptyOrBrokenTextGivesNoBoundaries() {
        assertTrue(PlateGeoJson.parse("").isEmpty())
        assertTrue(PlateGeoJson.parse("<html>404</html>").isEmpty())
        assertTrue(PlateGeoJson.parse(fixture.take(200)).isEmpty())
    }

    @Test
    fun plateNamesFromCodes() {
        assertEquals("Pacific", Plates.plateName("PA"))
        assertEquals("Nazca", Plates.plateName("NZ"))
        assertEquals("Philippine Sea", Plates.plateName("PS"))
        assertEquals("QQ", Plates.plateName("QQ"))
        assertEquals(52, Plates.NAMES.size)
        val b = PlateBoundary("NZ\\SA", "NZ", "SA", true, listOf(LatLon(0.0, 0.0), LatLon(1.0, 0.0)))
        assertEquals("the Nazca and South America plates", Plates.describe(b))
    }

    @Test
    fun dotsAreEvenlySpacedAlongTheLine() {
        val eq = PlateBoundary("E", "AF", "AN", false, listOf(LatLon(0.0, 0.0), LatLon(0.0, 10.5)))
        val d = Plates.dots(listOf(eq), stepDeg = 1.0)
        // 0, 1, ..., 10 degrees east: 11 dots, all on the equator.
        assertEquals(11, d.size)
        d.forEachIndexed { i, p ->
            assertEquals(0.0, p.lat, 1e-9)
            assertEquals(i.toDouble(), p.lon, 1e-9)
            assertFalse(p.subduction)
        }
    }

    @Test
    fun dotSpacingCarriesAcrossShortSegments() {
        // Ten 0.32-degree segments along a meridian (3.2 degrees in all) with a 1-degree step: 0, 1, 2, 3 -> 4
        // dots, not one per vertex.
        val pts = (0..10).map { LatLon(it * 0.32, 20.0) }
        val d = Plates.dots(listOf(PlateBoundary("M", "PA", "NA", true, pts)), stepDeg = 1.0)
        assertEquals(4, d.size)
        assertEquals(1.0, d[1].lat, 1e-6)
        assertEquals(2.0, d[2].lat, 1e-6)
        assertTrue(d.all { it.subduction && kotlin.math.abs(it.lon - 20.0) < 1e-6 })
    }

    @Test
    fun lengthOfAQuarterMeridian() {
        val b = PlateBoundary("Q", "A", "B", false, listOf(LatLon(0.0, 0.0), LatLon(45.0, 0.0), LatLon(90.0, 0.0)))
        assertEquals(90 * kmPerDeg, Plates.lengthKm(b), 1e-6)
    }

    @Test
    fun distanceToTheMiddleAndBeyondTheEndsOfAnArc() {
        val a = Plates.unit(LatLon(0.0, 0.0))
        val b = Plates.unit(LatLon(0.0, 10.0))
        // One degree north of the middle: the perpendicular distance.
        assertEquals(1.0, Math.toDegrees(Plates.arcDistance(Plates.unit(LatLon(1.0, 5.0)), a, b)), 1e-9)
        // Two degrees past the east end, on the same great circle: the distance to the end point.
        assertEquals(2.0, Math.toDegrees(Plates.arcDistance(Plates.unit(LatLon(0.0, 12.0)), a, b)), 1e-9)
        // Past the west end and off the line.
        val p = Plates.unit(LatLon(3.0, -4.0))
        assertEquals(Math.toDegrees(Plates.angle(p, a)), Math.toDegrees(Plates.arcDistance(p, a, b)), 1e-9)
        // A degenerate arc (a == b) is a point.
        assertEquals(1.0, Math.toDegrees(Plates.arcDistance(Plates.unit(LatLon(1.0, 0.0)), a, a)), 1e-9)
    }

    @Test
    fun nearestBoundaryPicksTheCloserLine() {
        val ridge = PlateBoundary("R", "AF", "SA", false, listOf(LatLon(-10.0, -15.0), LatLon(10.0, -15.0)))
        val trench = PlateBoundary("T", "NZ", "SA", true, listOf(LatLon(-10.0, -75.0), LatLon(10.0, -75.0)))
        val n = Plates.nearest(LatLon(0.0, -70.0), listOf(ridge, trench))
        assertNotNull(n)
        assertEquals("T", n!!.boundary.name)
        assertEquals(5 * kmPerDeg, n.distanceKm, 1e-6)
        assertNull(Plates.nearest(LatLon(0.0, 0.0), emptyList()))
    }

    @Test
    fun cardLines() {
        val trench = PlateBoundary("PA\\AU", "PA", "AU", true, listOf(LatLon(0.0, 0.0), LatLon(1.0, 0.0)))
        val ridge = PlateBoundary("AF-SA", "AF", "SA", false, listOf(LatLon(0.0, 0.0), LatLon(1.0, 0.0)))
        assertEquals(
            "1,234 km from the boundary between the Pacific and Australia plates, where one sinks under the other.",
            Plates.cardLine(com.munimtech.quakesphere.geo.NearestBoundary(trench, 1234.4)),
        )
        assertEquals(
            "On the boundary between the Africa and South America plates.",
            Plates.cardLine(com.munimtech.quakesphere.geo.NearestBoundary(ridge, 3.0)),
        )
    }

    @Test
    fun crossingTheDateLineIsShort() {
        // A line just east of the date line; a point just west of it is half a degree away, not 359.
        val b = PlateBoundary("PA-AU", "PA", "AU", false, listOf(LatLon(-10.0, -179.5), LatLon(10.0, -179.5)))
        val n = Plates.nearest(LatLon(0.0, 180.0), listOf(b))!!
        assertEquals(0.5 * kmPerDeg, n.distanceKm, 1e-6)
    }
}
