// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.QuakeCsv
import com.munimtech.quakesphere.geo.DipFit
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.geo.Sections
import com.munimtech.quakesphere.geo.SheetRule
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The cross-section window shows a dip only when the deep quakes line up on one sheet (R² >= 0.5). Numbers from
 * the 2026-12-04 data report: Tonga-Fiji R² 0.84 / 0.80, Andes 0.92 / 0.94, Hindu Kush 0.16 / 0.32 (M6.0+ / M6.3+).
 */
class SheetRuleTest {

    @Test
    fun thresholdIsInclusiveAndNullSafe() {
        assertNull(SheetRule.sheetOrNull(null))
        assertNull(SheetRule.sheetOrNull(DipFit(27, 0.27, 40.0, 15.1, 0.16)))
        assertNull(SheetRule.sheetOrNull(DipFit(10, 1.0, 0.0, 45.0, 0.4999)))
        val edge = DipFit(10, 1.0, 0.0, 45.0, 0.5)
        assertEquals(edge, SheetRule.sheetOrNull(edge))
        assertTrue(SheetRule.isSheet(DipFit(66, 0.92, 10.0, 42.7, 0.84)))
        assertFalse(SheetRule.isSheet(DipFit(13, 1.05, 0.0, 46.5, 0.32)))
    }

    @Test
    fun hinduKushShowsNoDipWhileTongaAndTheAndesDo() {
        val f = File("src/main/assets/catalog_m6_2000_2026.csv")
        assumeTrue("bundled catalogue not present; skipped", f.exists())
        val cat = Catalog(QuakeCsv.parse(f.readText()), "USGS")
        val sb = StringBuilder("dip shown only when R2 >= ${SheetRule.MIN_R2}\n")
        var checked = 0
        for (name in listOf("Tonga-Fiji", "Andes", "Hindu Kush", "Japan-Kurils", "Indonesia")) {
            val s = Sections.named(name)
            assertNotNull("preset $name", s)
            for (minMag in doubleArrayOf(6.0, 6.3)) {
                val qs = cat.quakes.filter { it.mag >= minMag }
                val pts = SectionMath.select(
                    s!!,
                    DoubleArray(qs.size) { qs[it].lat },
                    DoubleArray(qs.size) { qs[it].lon },
                    DoubleArray(qs.size) { qs[it].depthKm },
                )
                val fit = SectionMath.fitDip(pts)
                val shown = SheetRule.sheetOrNull(fit)
                sb.append(String.format(Locale.US, "  %-13s M%.1f+  n=%3d  ", name, minMag, pts.size))
                sb.append(
                    if (fit == null) "no fit (fewer than 8 below 70 km)\n"
                    else String.format(Locale.US, "fit n=%d dip %.1f deg r2=%.2f -> %s\n",
                        fit.n, fit.dipDeg, fit.r2, if (shown != null) "dip shown" else "no dip shown")
                )
                when (name) {
                    "Tonga-Fiji", "Andes" -> {
                        assertNotNull("$name M$minMag should show a dip\n$sb", shown); checked++
                    }
                    "Hindu Kush" -> {
                        assertNotNull("Hindu Kush M$minMag should still have a raw fit\n$sb", fit)
                        assertNull("Hindu Kush M$minMag should show no dip\n$sb", shown); checked++
                    }
                }
            }
        }
        File("build/quakesphere-sheet-rule.txt").writeText(sb.toString())
        println(sb)
        assertEquals(6, checked)
    }
}
