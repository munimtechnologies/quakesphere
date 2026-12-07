// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.Quake
import com.munimtech.quakesphere.geo.LatLon
import com.munimtech.quakesphere.geo.PlateBoundary
import com.munimtech.quakesphere.geo.Plates
import com.munimtech.quakesphere.tour.TourScript
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The "far from any plate edge" stop, on a hand-made catalogue: Tohoku 2011 (next to the one boundary line, a
 * stand-in for the Japan trench), Bonin 2015 (deepest) and Kilauea 2018 (Hawaii, thousands of km from it).
 */
class TourFarStopTest {
    private fun t(s: String) = Instant.parse(s).toEpochMilli()

    private val tohoku = Quake("tohoku", t("2011-03-11T05:46:24Z"), 38.30, 142.37, 29.0, 9.1, "near the east coast of Honshu, Japan")
    private val bonin = Quake("bonin", t("2015-05-30T11:23:02Z"), 27.84, 140.49, 670.0, 7.9, "Bonin Islands, Japan region")
    private val hawaii = Quake("hawaii", t("2018-05-04T22:32:54Z"), 19.318, -155.000, 5.8, 6.9, "16 km SSW of Leilani Estates, Hawaii")

    private val trench = PlateBoundary(
        "PA/OK", "PA", "OK", true,
        listOf(LatLon(35.0, 142.0), LatLon(40.0, 144.0), LatLon(45.0, 148.0)),
    )

    private val catalog = Catalog(listOf(tohoku, bonin, hawaii).sortedBy { it.timeMillis }, "test")

    @Test
    fun theFarStopComesAfterJapanWhenPlatesAreGiven() {
        val ids = TourScript.build(catalog, plates = listOf(trench)).map { it.id }
        assertEquals(listOf("welcome", "depths", "largest", "deepest", "japan", "far", "replay", "yours"), ids)
        // Without plate boundaries the stop is left out and nothing else changes.
        val without = TourScript.build(catalog).map { it.id }
        assertEquals(listOf("welcome", "depths", "largest", "deepest", "japan", "replay", "yours"), without)
    }

    @Test
    fun theFarStopNamesTheQuakeItsDistanceAndWhy() {
        val far = TourScript.build(catalog, plates = listOf(trench)).first { it.id == "far" }
        assertEquals(hawaii, far.select)
        assertEquals(19.318, far.face!!.lat, 1e-9)
        assertEquals("Far from any plate edge", far.title)
        assertTrue(far.body, far.body.startsWith("Most big quakes strike where plates meet. This one did not: magnitude 6.9, 16 km SSW of Leilani Estates, Hawaii, on 4 May 2018, "))
        assertTrue(far.body, far.body.contains(" km from the nearest plate boundary. Hawaii sits in the middle of the Pacific plate"))
        val exact = Plates.nearest(LatLon(hawaii.lat, hawaii.lon), listOf(trench))!!.distanceKm
        assertTrue("distance $exact", exact > 5000.0)
        assertTrue(far.body, far.body.contains(String.format(java.util.Locale.US, "%,.0f km", exact)))
    }

    @Test
    fun aQuakeAwayFromHawaiiGetsTheGeneralSentence() {
        val outback = Quake("outback", t("2016-05-20T18:14:04Z"), -25.566, 129.884, 10.0, 6.1, "central Australia")
        val c = Catalog(listOf(tohoku, bonin, outback).sortedBy { it.timeMillis }, "test")
        val far = TourScript.build(c, plates = listOf(trench)).first { it.id == "far" }
        assertEquals(outback, far.select)
        assertTrue(far.body, far.body.endsWith("Quakes inside a plate are rarer, and what sets them off differs from place to place."))
    }

    @Test
    fun noFarStopWhenEveryQuakeIsNearABoundary() {
        val near = Catalog(listOf(tohoku), "test")
        assertFalse(TourScript.build(near, plates = listOf(trench)).any { it.id == "far" })
    }

    @Test
    fun theQuickPassFindsTheTrueFarthest() {
        assertNull(TourScript.farthestFromBoundaries(catalog.quakes, emptyList()))
        assertNull(TourScript.farthestFromBoundaries(emptyList(), listOf(trench)))
        val f = TourScript.farthestFromBoundaries(catalog.quakes, listOf(trench), shortlist = 1)
        assertNotNull(f)
        assertEquals(hawaii, f!!.quake)
        val exact = catalog.quakes.maxOf { Plates.nearest(LatLon(it.lat, it.lon), listOf(trench))!!.distanceKm }
        assertEquals(exact, f.nearest.distanceKm, 1e-9)
    }

    @Test
    fun theMagnitudeFilterApplies() {
        // At M7.0+ Hawaii (M6.9) is hidden, so the far stop falls to the farthest shown quake, Bonin (far enough too).
        val far = TourScript.build(catalog, minMag = 7.0, plates = listOf(trench)).first { it.id == "far" }
        assertEquals(bonin, far.select)
    }
}
