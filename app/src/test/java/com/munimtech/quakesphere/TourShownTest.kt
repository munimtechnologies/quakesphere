// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.Quake
import com.munimtech.quakesphere.tour.TourScript
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tour's welcome counts the whole M6+ catalogue. When the magnitude filter hides part of it (the app opens
 * at M6.3+), the welcome also says how many dots are on show, so its numbers match what the user sees.
 * Hand count: 6 quakes; at M6.3+ four remain (6.3, 7.9, 9.1, 9.1).
 */
class TourShownTest {
    private fun t(s: String) = Instant.parse(s).toEpochMilli()

    private val catalog = Catalog(
        listOf(
            Quake("a", t("2003-02-01T00:00:00Z"), -20.0, -175.0, 120.0, 6.1, "Tonga region"),
            Quake("sumatra", t("2004-12-26T00:58:53Z"), 3.30, 95.98, 30.0, 9.1, "off the west coast of northern Sumatra"),
            Quake("b", t("2008-06-01T00:00:00Z"), -33.0, -72.0, 40.0, 6.3, "offshore central Chile"),
            Quake("tohoku", t("2011-03-11T05:46:24Z"), 38.30, 142.37, 29.0, 9.1, "near the east coast of Honshu, Japan"),
            Quake("c", t("2013-04-01T00:00:00Z"), 36.5, 70.8, 210.0, 6.2, "Hindu Kush region, Afghanistan"),
            Quake("bonin", t("2015-05-30T11:23:02Z"), 27.84, 140.49, 670.0, 7.9, "Bonin Islands, Japan region"),
        ).sortedBy { it.timeMillis },
        "test",
    )

    @Test
    fun atTheFullCatalogueTheWelcomeIsUnchanged() {
        val w = TourScript.build(catalog).first { it.id == "welcome" }
        assertTrue(w.body, w.body.contains("the 6 earthquakes"))
        assertFalse(w.body, w.body.contains("on show"))
        assertEquals("", TourScript.shownWords(catalog.quakes, 6.0))
    }

    @Test
    fun aHigherFilterSaysHowManyAreOnShow() {
        val w = TourScript.build(catalog, minMag = 6.3).first { it.id == "welcome" }
        assertTrue(w.body, w.body.contains("the 6 earthquakes"))
        assertTrue(w.body, w.body.endsWith(" Now the 4 of magnitude 6.3 or more are on show; lower the magnitude slider to see them all."))
    }

    @Test
    fun nothingIsSaidWhenTheFilterHidesNothing() {
        assertEquals("", TourScript.shownWords(catalog.quakes.filter { it.mag >= 6.3 }, 6.3))
    }
}
