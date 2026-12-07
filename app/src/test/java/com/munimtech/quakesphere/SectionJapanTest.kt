// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.QuakeCsv
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.geo.Sections
import java.io.File
import java.util.Locale
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The Japan stop's slice (preset "Japan-Kurils"), re-aimed on 2026-12-05.
 *
 * The old slice, (39.0 N, 145.5 E) to (42.5 N, 128.5 E), held too few quakes below 70 km for a dip fit even at
 * M6.0+. The new one runs from just east of the Japan Trench, (38.5 N, 144.5 E), under the 2011 Tohoku
 * epicentre and northern Honshu, across the Sea of Japan to (44.5 N, 128.0 E), past the deep quakes under the
 * Russia-China border (the 2002 M7.3 at 566 km among them). A hand count on the bundled catalogue finds 10 M6.0+
 * quakes below 70 km inside it (two at 108-124 km under Honshu, eight at 392-586 km under the Russian coast)
 * on one sheet dipping about 25 degrees (r2 about 0.98). The asserts leave room around those hand numbers.
 * At the tour's default M6.3+ only about 7 of them remain, fewer than the 8 the fit needs, so the tour caption
 * keeps no dip there; this test prints both filters.
 */
class SectionJapanTest {

    @Test
    fun japanSliceRunsFromTheTrenchToTheSeaOfJapan() {
        val found = Sections.named("Japan-Kurils")
        assertNotNull(found)
        val s = found!!
        assertTrue("starts east of the trench: ${s.a}", s.a.lon > 143.5 && s.a.lat in 37.0..40.0)
        assertTrue("ends west of the deep quakes: ${s.b}", s.b.lon < 129.5 && s.b.lat in 43.0..46.0)
        val len = SectionMath.lengthKm(s)
        assertTrue("length $len km", len in 1400.0..1700.0)
    }

    @Test
    fun japanSliceShowsThePacificPlateSinkingUnderJapan() {
        val f = File("src/main/assets/catalog_m6_2000_2026.csv")
        assumeTrue("bundled catalogue not present; skipped", f.exists())
        val cat = Catalog(QuakeCsv.parse(f.readText()), "USGS")
        val s = Sections.named("Japan-Kurils")!!
        val sb = StringBuilder()
        sb.append(String.format(Locale.US, "Japan-Kurils slice %s -> %s, %.0f km long, half-width %.0f km\n",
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
                else String.format(Locale.US, "dip %.1f deg towards the %s (n=%d, r2=%.3f)\n",
                    fit.dipDeg, SectionMath.dipDirection(s, fit), fit.n, fit.r2)
            )
            for (p in deep) {
                val q = qs[p.index]
                sb.append(String.format(Locale.US, "   %7.1f km along  %+7.1f km off  %6.1f km deep  M%.1f  %s  %s\n",
                    p.alongKm, p.crossKm, p.depthKm, q.mag, q.id, q.place))
            }
            val tohoku = qs.indexOfFirst { it.id == "official20110311054624120_30" }
            val tohokuIn = pts.firstOrNull { it.index == tohoku }
            sb.append("   Tohoku 2011 in the slice: ${tohokuIn != null}" +
                (tohokuIn?.let { String.format(Locale.US, " (%.0f km along, %+.0f km off)", it.alongKm, it.crossKm) } ?: "") + "\n")

            if (minMag == 6.0) {
                checked = true
                assertTrue("Tohoku 2011 should lie inside the slice", tohokuIn != null)
                assertTrue("deepest $deepest km", deepest >= 560.0)
                assertNotNull("no dip fit at M6.0+\n$sb", fit)
                val fit6 = fit!!
                assertTrue("fit uses ${fit6.n} quakes\n$sb", fit6.n in 9..13)
                assertTrue("dip ${fit6.dipDeg}\n$sb", fit6.dipDeg in 18.0..32.0)
                assertTrue("r2 ${fit6.r2}\n$sb", fit6.r2 >= 0.9)
                assertTrue("the plate should deepen towards the Sea of Japan end (b)\n$sb", fit6.slope > 0.0)
                val dir = SectionMath.dipDirection(s, fit6)
                assertTrue("dips towards the $dir", dir == "west" || dir == "northwest")
            }
        }
        File("build/quakesphere-japan-slice.txt").writeText(sb.toString())
        println(sb)
        assertTrue(checked)
    }
}
