// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.Quake
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.geo.Sections
import com.munimtech.quakesphere.tour.TourPlayer
import com.munimtech.quakesphere.tour.TourScript
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guided tour on a small hand-made catalogue whose numbers are worked out by hand:
 * 20 quakes (M6.5) laid along the Tonga slice, deepening from 20 km at its east end to 620 km at its west end;
 * two M9.1 quakes (Sumatra 2004, Tohoku 2011, both 30 km or shallower); one M7.9 at 670 km (Bonin 2015).
 *   total 23; shallower than 70 km: Tonga i = 0, 1 (20.0, 51.6 km) + Sumatra + Tohoku = 4 -> 17%;
 *   300 km or deeper: Tonga i = 9..19 (304 .. 620 km) = 11, + Bonin = 12;
 *   magnitude 7+: 3; energy of M9.1 vs M7: 10^(1.5 * 2.1) = 1412.5 -> "1,400".
 */
class TourTest {
    private fun t(s: String) = Instant.parse(s).toEpochMilli()

    private val tongaSection = Sections.named("Tonga-Fiji")!!

    private val tongaQuakes = (0 until 20).map { i ->
        // Half a step in from each end, so rounding never pushes a quake just outside the slice.
        val p = SectionMath.pointAt(tongaSection, (i + 0.5) / 20.0)
        Quake("tonga$i", t("2005-01-01T00:00:00Z") + i * 86_400_000L * 200, p.lat, p.lon, 20.0 + 600.0 * i / 19.0, 6.5, "Fiji region")
    }
    private val sumatra = Quake("sumatra", t("2004-12-26T00:58:53Z"), 3.30, 95.98, 30.0, 9.1, "off the west coast of northern Sumatra")
    private val tohoku = Quake("tohoku", t("2011-03-11T05:46:24Z"), 38.30, 142.37, 29.0, 9.1, "near the east coast of Honshu, Japan")
    private val bonin = Quake("bonin", t("2015-05-30T11:23:02Z"), 27.84, 140.49, 670.0, 7.9, "Bonin Islands, Japan region")

    private val catalog = Catalog((tongaQuakes + sumatra + tohoku + bonin).sortedBy { it.timeMillis }, "test")

    @Test
    fun buildsEveryStopInOrder() {
        val tour = TourScript.build(catalog)
        assertEquals(listOf("welcome", "depths", "largest", "tonga", "deepest", "japan", "replay", "yours"), tour.map { it.id })
        val total = TourScript.totalSeconds(tour)
        assertTrue("tour lasts $total s", total in 90.0..110.0)
    }

    @Test
    fun captionsCarryTheCataloguesOwnNumbers() {
        val tour = TourScript.build(catalog).associateBy { it.id }
        assertTrue(tour["welcome"]!!.body, tour["welcome"]!!.body.contains("the 23 earthquakes") && tour["welcome"]!!.body.contains("from 2004 to 2015"))
        assertEquals("Every big earthquake since 2004", tour["welcome"]!!.title)
        assertEquals(3.0f, tour["welcome"]!!.stretch)
        val depths = tour["depths"]!!.body
        assertTrue(depths, depths.startsWith("17% of them") && depths.contains("Yet 12 struck deeper than 300 km"))
        val replay = tour["replay"]!!
        assertTrue(replay.body, replay.body.contains("Each of the 3 quakes of magnitude 7 or more"))
        assertTrue(replay.startReplay)
        assertEquals("2004 to 2015 in 45 seconds", replay.title)
    }

    @Test
    fun theLargestNamesBothTiedGiantsAndTheirEnergy() {
        val s = TourScript.build(catalog).first { it.id == "largest" }
        assertTrue(s.body, s.body.startsWith("Two quakes tie for the top at magnitude 9.1"))
        assertTrue(s.body, s.body.contains("off the west coast of northern Sumatra on 26 Dec 2004"))
        assertTrue(s.body, s.body.contains("near the east coast of Honshu, Japan on 11 Mar 2011"))
        assertTrue(s.body, s.body.contains("about 1,400 times the energy of a magnitude 7"))
        assertEquals(sumatra, s.select) // the first of the tie, in time order
        assertEquals(3.30, s.face!!.lat, 1e-9)
    }

    @Test
    fun tongaSliceCountsDeepestAndDip() {
        val sum = TourScript.summarise(catalog, tongaSection, 6.0)
        assertEquals(20, sum.count)
        assertEquals(620.0, sum.deepestKm, 1e-9)
        assertNotNull(sum.fit)
        assertEquals("towards the west", sum.dipWords())
        val s = TourScript.build(catalog).first { it.id == "tonga" }
        assertTrue(s.body, s.body.contains("It holds 20 quakes within 150 km of the cut, the deepest 620 km down."))
        assertTrue(s.body, s.body.contains("towards the west: the Pacific plate"))
        assertEquals(tongaSection, s.section)
        assertTrue(s.clearSelection)
    }

    @Test
    fun theDeepestAndJapanStops() {
        val tour = TourScript.build(catalog).associateBy { it.id }
        val d = tour["deepest"]!!
        assertEquals(bonin, d.select)
        assertTrue(d.body, d.body.contains("670 km down, below the 660 km boundary"))
        val j = tour["japan"]!!
        assertEquals(tohoku, j.select) // Sumatra ties on magnitude but is far from Japan
        assertTrue(j.body, j.body.contains("magnitude 9.1, near the east coast of Honshu, Japan, on 11 Mar 2011, only 29 km down"))
        assertEquals("Japan-Kurils", j.section!!.name)
    }

    @Test
    fun aHigherMagnitudeFilterDropsTheEmptyTongaSlice() {
        assertEquals(0, TourScript.summarise(catalog, tongaSection, 7.0).count)
        val ids = TourScript.build(catalog, minMag = 7.0).map { it.id }
        assertFalse(ids.contains("tonga"))
        assertTrue(ids.contains("deepest"))
    }

    @Test
    fun anEmptyCatalogueHasNoTour() {
        assertTrue(TourScript.build(Catalog.EMPTY).isEmpty())
    }

    @Test
    fun roundWordsKeepsTwoSignificantFigures() {
        assertEquals("1,400", TourScript.roundWords(1412.5))
        assertEquals("32", TourScript.roundWords(31.6))
        assertEquals("5", TourScript.roundWords(5.0))
        assertEquals("120,000", TourScript.roundWords(123_456.0))
        assertEquals(1.0, TourScript.energyVsM7(7.0), 1e-12)
        assertEquals(31.6227766, TourScript.energyVsM7(8.0), 1e-6)
    }

    @Test
    fun playerAdvancesOnItsClockAndStops() {
        val steps = TourScript.build(catalog)
        val p = TourPlayer(steps)
        assertFalse(p.running)
        assertNull(p.tick(1.0))
        assertEquals("welcome", p.start()!!.id)
        assertNull(p.tick(5.0))
        assertEquals(5.0 / 11.0, p.progress(), 1e-9)
        assertEquals("depths", p.tick(6.0)!!.id)
        assertEquals("largest", p.next()!!.id)
        assertEquals("depths", p.previous()!!.id)
        assertEquals(0.0, p.progress(), 1e-12)
        p.stop()
        assertFalse(p.running)
        assertNull(p.next())

        // Running to the end stops the player.
        p.start()
        var guard = 0
        while (p.running && guard++ < 10_000) p.tick(0.5)
        assertFalse(p.running)
        assertNull(p.current)
    }
}
