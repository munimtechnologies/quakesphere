// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.QuakeCsv
import com.munimtech.quakesphere.geo.SlabCompare
import com.munimtech.quakesphere.geo.SlabRow
import com.munimtech.quakesphere.geo.Sections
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
 * The side-by-side view of the ready-made slices. Expected from the v0.9.0 build's SheetRuleTest output: at M6.0+
 * Indonesia 68.3°, Tonga-Fiji 42.7°, Andes 37.4°, Japan-Kurils 24.4° are drawn and the Hindu Kush (R² 0.16) is not;
 * at M6.3+ Japan-Kurils has only 7 deep quakes, so Indonesia 66.9°, Tonga-Fiji 41.1° and the Andes 40.0° remain.
 */
class SlabCompareTest {

    @Test
    fun runGrowsAsTheDipFlattens() {
        assertEquals(100.0, SlabCompare.runKm(45.0, 170.0), 1e-9)
        assertEquals(0.0, SlabCompare.runKm(30.0, 50.0), 0.0)
        assertEquals(0.0, SlabCompare.runKm(30.0, SlabCompare.TOP_KM), 0.0)
        assertTrue(SlabCompare.runKm(24.4, 586.0) > SlabCompare.runKm(68.3, 649.0) * 3)
        assertTrue(SlabCompare.runKm(90.0, 600.0) < 1.0)
        assertTrue(SlabCompare.runKm(0.0, 600.0).isFinite())
    }

    @Test
    fun emptyCatalogueDrawsNothing() {
        val rows = SlabCompare.rows(Catalog.EMPTY, 6.0)
        assertEquals(Sections.presets.size, rows.size)
        assertTrue(SlabCompare.drawn(rows).isEmpty())
        assertEquals(0.0, SlabCompare.widestRunKm(rows), 0.0)
        assertNull(SlabCompare.summary(rows))
    }

    @Test
    fun bundledCatalogueComparesFourSlabs() {
        val f = File("src/main/assets/catalog_m6_2000_2026.csv")
        assumeTrue("bundled catalogue not present; skipped", f.exists())
        val cat = Catalog(QuakeCsv.parse(f.readText()), "USGS")
        val sb = StringBuilder("slabs side by side (each line from 70 km down to the slice's deepest quake, true scale)\n")

        val m60 = SlabCompare.rows(cat, 6.0)
        report(sb, "M6.0+", m60)
        assertEquals(Sections.presets.map { it.name }, m60.map { it.name })
        val drawn60 = SlabCompare.drawn(m60).map { it.name }
        assertEquals("drawn at M6.0+, steepest first\n$sb", listOf("Indonesia", "Tonga-Fiji", "Andes", "Japan-Kurils"), drawn60)
        val hk = m60.first { it.name == "Hindu Kush" }
        assertNotNull(hk.fit)
        assertFalse(hk.sheet)
        assertNull(hk.direction)
        for (r in SlabCompare.drawn(m60)) {
            assertEquals("${r.name}: the fit uses every deep quake", r.deep, r.fit!!.n)
            assertNotNull(r.direction)
            assertTrue("${r.name} deepest ${r.deepestKm}", r.deepestKm in 400.0..700.0)
        }
        val indo = m60.first { it.name == "Indonesia" }
        assertTrue(indo.fit!!.dipDeg in 60.0..75.0)
        assertEquals("north", indo.direction)
        val japan = m60.first { it.name == "Japan-Kurils" }
        assertTrue(japan.fit!!.dipDeg in 20.0..30.0)
        val widest = SlabCompare.widestRunKm(m60)
        assertTrue("widest run $widest km (Japan-Kurils)", widest in 900.0..1400.0)
        val summary60 = SlabCompare.summary(m60)
        assertNotNull(summary60)
        assertTrue(summary60!!.startsWith("Steepest here: Indonesia, about 68°. Shallowest: Japan-Kurils, about 24°."))

        val m63 = SlabCompare.rows(cat, 6.3)
        report(sb, "M6.3+", m63)
        assertEquals("drawn at M6.3+\n$sb", listOf("Indonesia", "Tonga-Fiji", "Andes"), SlabCompare.drawn(m63).map { it.name })
        assertNull(m63.first { it.name == "Japan-Kurils" }.fit)

        File("build/quakesphere-slab-compare.txt").writeText(sb.toString())
        println(sb)
    }

    private fun report(sb: StringBuilder, label: String, rows: List<SlabRow>) {
        sb.append(label).append('\n')
        for (r in rows) {
            val fit = r.fit
            sb.append(String.format(Locale.US, "  %-13s in slice %3d, deep %3d, deepest %4.0f km  ", r.name, r.inSlice, r.deep, r.deepestKm))
            sb.append(
                when {
                    fit == null -> "no fit\n"
                    !r.sheet -> String.format(Locale.US, "dip %.1f r2 %.2f -> not drawn\n", fit.dipDeg, fit.r2)
                    else -> String.format(
                        Locale.US, "dip %.1f towards the %s r2 %.2f, run %.0f km -> drawn\n",
                        fit.dipDeg, r.direction, fit.r2, SlabCompare.runKm(fit.dipDeg, r.deepestKm),
                    )
                }
            )
        }
        sb.append(String.format(Locale.US, "  widest run %.0f km\n  %s\n", SlabCompare.widestRunKm(rows), SlabCompare.summary(rows)))
    }
}
