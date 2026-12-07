// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.QuakeCsv
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.geo.Sections
import com.munimtech.quakesphere.geo.SheetRule
import java.io.File
import java.util.Locale
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The "Indonesia" preset slice, re-aimed on 2026-12-06.
 *
 * The old slice, (11.5 S, 112.0 E) to (3.0 S, 113.5 E) with the usual 150 km half-width, crossed Java where
 * the catalogue holds few M6+ quakes below 70 km: 5 quakes in all at M6.0+, 2 at M6.3+, and no dip fit.
 * The new one runs due north along 120.75 E from the Sunda trench south of Sumbawa and Flores, (11.0 S), to the
 * Flores Sea, (4.0 S), and takes quakes within 400 km of the line, because the deep M6+ quakes there are spread
 * along the arc (117.5-124.0 E) rather than bunched on one meridian. A hand count on the bundled catalogue finds
 * 15 M6.0+ quakes below 70 km in it: three shallow anchors on the slab (79 km south of Dompu, 75 km near Timor,
 * 265 km north of Maumere) and twelve at 521-649 km under the Flores Sea. By hand they fit one sheet dipping
 * about 68 degrees towards the north (r2 about 0.94), far steeper than Tonga (about 42), the Andes (about 38)
 * or Japan (about 25). At M6.3+ about 9 remain (one shallow anchor, so that fit leans on a single quake); this
 * test prints both filters but asserts only M6.0+. The asserts leave room around the hand numbers.
 */
class SectionIndonesiaTest {

    @Test
    fun indonesiaSliceRunsNorthFromTheSundaTrench() {
        val found = Sections.named("Indonesia")
        assertNotNull(found)
        val s = found!!
        assertTrue("starts at the trench: ${s.a}", s.a.lat in -12.0..-10.0 && s.a.lon in 119.5..122.0)
        assertTrue("ends in the Flores Sea: ${s.b}", s.b.lat in -5.0..-3.0 && s.b.lon in 119.5..122.0)
        assertTrue("half-width ${s.halfWidthKm}", s.halfWidthKm in 350.0..450.0)
        val len = SectionMath.lengthKm(s)
        assertTrue("length $len km", len in 700.0..850.0)
    }

    @Test
    fun indonesiaSliceShowsASteepSlabUnderTheFloresSea() {
        val f = File("src/main/assets/catalog_m6_2000_2026.csv")
        assumeTrue("bundled catalogue not present; skipped", f.exists())
        val cat = Catalog(QuakeCsv.parse(f.readText()), "USGS")
        val s = Sections.named("Indonesia")!!
        val sb = StringBuilder()
        sb.append(String.format(Locale.US, "Indonesia slice %s -> %s, %.0f km long, half-width %.0f km\n",
            s.a, s.b, SectionMath.lengthKm(s), s.halfWidthKm))

        var checked = false
        for (minMag in doubleArrayOf(6.0, 6.3)) {
            val qs = cat.quakes.filter { it.mag >= minMag }
            val pts = SectionMath.select(
                s,
                DoubleArray(qs.size) { qs[it].lat },
                DoubleArray(qs.size) { qs[it].lon },
                DoubleArray(qs.size) { qs[it].depthKm },
            )
            val deep = pts.filter { it.depthKm >= 70.0 }.sortedBy { it.alongKm }
            val fit = SectionMath.fitDip(pts)
            val deepest = pts.maxOfOrNull { it.depthKm } ?: 0.0
            sb.append(String.format(Locale.US, "M%.1f+: %d quakes in the slice, %d below 70 km, deepest %.0f km, ",
                minMag, pts.size, deep.size, deepest))
            sb.append(
                if (fit == null) "no fit\n"
                else String.format(Locale.US, "dip %.1f deg towards the %s (n=%d, r2=%.3f, %s)\n",
                    fit.dipDeg, SectionMath.dipDirection(s, fit), fit.n, fit.r2,
                    if (SheetRule.isSheet(fit)) "shown" else "not shown")
            )
            for (p in deep) {
                val q = qs[p.index]
                sb.append(String.format(Locale.US, "   %7.1f km along  %+7.1f km off  %6.1f km deep  M%.1f  %s  %s\n",
                    p.alongKm, p.crossKm, p.depthKm, q.mag, q.id, q.place))
            }

            if (minMag == 6.0) {
                checked = true
                assertTrue("deepest $deepest km\n$sb", deepest >= 640.0)
                assertNotNull("no dip fit at M6.0+\n$sb", fit)
                val fit6 = fit!!
                assertTrue("fit uses ${fit6.n} quakes\n$sb", fit6.n in 13..17)
                assertTrue("dip ${fit6.dipDeg}\n$sb", fit6.dipDeg in 60.0..75.0)
                assertTrue("r2 ${fit6.r2}\n$sb", fit6.r2 >= 0.85)
                assertTrue("the window should show this dip\n$sb", SheetRule.isSheet(fit6))
                assertTrue("the plate should deepen towards the Flores Sea end (b)\n$sb", fit6.slope > 0.0)
                val dir = SectionMath.dipDirection(s, fit6)
                assertTrue("dips towards the $dir\n$sb", dir == "north")
            }
        }
        File("build/quakesphere-indonesia-slice.txt").writeText(sb.toString())
        println(sb)
        assertTrue(checked)
    }
}
