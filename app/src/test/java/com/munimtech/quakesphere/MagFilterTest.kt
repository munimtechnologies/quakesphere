// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.QuakeCsv
import com.munimtech.quakesphere.ui.MagFilter
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The magnitude sliders hold Floats; the catalogue holds Doubles. Widening 6.3f gives 6.300000190734863, which
 * hid every M6.3 quake at the "M6.3 and larger" setting up to v0.10.0. MagFilter.threshold fixes that.
 */
class MagFilterTest {
    @Test
    fun widenedFloatsSitAboveTheirOwnMagnitude() {
        // The bug being fixed: these settings hid the quakes of exactly the magnitude they name.
        for (m in listOf("6.3", "6.4", "6.8", "6.9", "7.3")) {
            assertTrue(m, m.toFloat().toDouble() > m.toDouble())
        }
    }

    @Test
    fun thresholdIsTheShownMagnitudeForEverySliderStep() {
        // Every tenth on both sliders (live 2.5-6.5, catalogue 6.0-8.0).
        for (i in 25..80) {
            val text = String.format(Locale.US, "%.1f", i / 10.0)
            val t = MagFilter.threshold(text.toFloat())
            assertEquals(text, text.toDouble(), t, 0.0)
            assertTrue(text, text.toDouble() >= t)
        }
        val mags = listOf(6.2, 6.3, 6.35, 7.0)
        assertEquals(3, mags.count { it >= MagFilter.threshold(6.3f) })
        assertEquals(2, mags.count { it >= 6.3f.toDouble() }) // what v0.10.0 showed
    }

    @Test
    fun realCatalogueCountsAtTheDefaultSetting() {
        val qf = File("src/main/assets/catalog_m6_2000_2026.csv")
        assumeTrue("bundled catalogue not present; skipped", qf.exists())
        val cat = Catalog(QuakeCsv.parse(qf.readText()), "USGS")
        val exact = cat.quakes.count { it.mag >= 6.3 }
        val before = cat.quakes.count { it.mag >= 6.3f.toDouble() }
        val after = cat.quakes.count { it.mag >= MagFilter.threshold(6.3f) }
        println(String.format(Locale.US, "M6.3+ quakes: %d in the catalogue; shown before the fix %d (%d hidden); shown now %d", exact, before, exact - before, after))
        assertEquals(exact, after)
    }
}
