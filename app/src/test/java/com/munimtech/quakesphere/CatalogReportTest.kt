// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.QuakeCsv
import com.munimtech.quakesphere.geo.DepthClass
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.geo.Sections
import com.munimtech.quakesphere.tour.TourScript
import java.io.File
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs only when the build has put the real USGS catalogue into the assets (ci/build-headless.sh does). Checks
 * it parsed sanely and writes build/quakesphere-data-report.txt: counts by year and depth class, the largest and
 * deepest quakes, what each preset slice holds (count, deepest, fitted dip and direction), and the guided tour
 * exactly as the app will narrate it at the default magnitude filter (it doubles as the demo video script).
 */
class CatalogReportTest {
    @Test
    fun reportOnTheBundledCatalogue() {
        val f = File("src/main/assets/catalog_m6_2000_2026.csv")
        assumeTrue("bundled catalogue not present; skipped", f.exists())
        val cat = Catalog(QuakeCsv.parse(f.readText()), "USGS")
        val sb = StringBuilder()
        fun line(s: String) { sb.append(s).append('\n') }
        line("quakes parsed: ${cat.quakes.size}")
        line("span: ${Instant.ofEpochMilli(cat.startMillis)} .. ${Instant.ofEpochMilli(cat.endMillis)}")
        DepthClass.entries.forEach { c -> line("  ${c.label}: ${cat.quakes.count { DepthClass.of(it.depthKm) == c }}") }
        line("  M6.3+ (default filter): ${cat.quakes.count { it.mag >= 6.3 }}; M7+: ${cat.quakes.count { it.mag >= 7.0 }}; M8+: ${cat.quakes.count { it.mag >= 8.0 }}")
        line("")
        line("largest 8:")
        cat.quakes.sortedByDescending { it.mag }.take(8).forEach {
            line(String.format(Locale.US, "  M%.1f  %5.0f km  %s  %s  %s", it.mag, it.depthKm, Instant.ofEpochMilli(it.timeMillis), it.id, it.place))
        }
        line("deepest 8:")
        cat.quakes.sortedByDescending { it.depthKm }.take(8).forEach {
            line(String.format(Locale.US, "  %5.1f km  M%.1f  %s  %s  %s", it.depthKm, it.mag, Instant.ofEpochMilli(it.timeMillis), it.id, it.place))
        }
        line("")
        line("preset slices at M6.0+ and M6.3+ (count, deepest, dip fit on quakes >= 70 km):")
        for (s in Sections.presets) {
            for (m in listOf(6.0, 6.3)) {
                val sum = TourScript.summarise(cat, s, m)
                val fit = sum.fit
                line(
                    String.format(
                        Locale.US, "  %-13s M%.1f+  n=%4d  deepest %5.0f km  %s",
                        s.name, m, sum.count, sum.deepestKm,
                        if (fit == null) "no fit" else String.format(
                            Locale.US, "dip %4.1f deg %s (n=%d, r2=%.2f), length %.0f km",
                            fit.dipDeg, SectionMath.dipDirection(s, fit), fit.n, fit.r2, SectionMath.lengthKm(s),
                        ),
                    )
                )
            }
        }
        line("")
        val byYear = cat.quakes.groupingBy { Instant.ofEpochMilli(it.timeMillis).atZone(java.time.ZoneOffset.UTC).year }.eachCount()
        line("per year: " + byYear.toSortedMap().entries.joinToString(", ") { "${it.key}:${it.value}" })
        line("")
        val tour = TourScript.build(cat, minMag = 6.3)
        line(String.format(Locale.US, "guided tour at M6.3+ (%d stops, %.0f s):", tour.size, TourScript.totalSeconds(tour)))
        tour.forEachIndexed { i, s ->
            line(String.format(Locale.US, "  %d. [%s, %.0f s] %s", i + 1, s.id, s.seconds, s.title))
            line("     " + s.body)
            val what = listOfNotNull(
                s.select?.let { "select ${it.id}" },
                if (s.clearSelection) "clear selection" else null,
                s.face?.let { String.format(Locale.US, "face %.1f, %.1f", it.lat, it.lon) },
                s.section?.let { "slice ${it.name}" },
                s.stretch?.let { "stretch ${it}x" },
                if (s.startReplay) "start replay" else null,
                s.spin?.let { if (it) "spin" else "no spin" },
            )
            line("     -> " + what.joinToString(", "))
        }
        File("build").mkdirs()
        File("build/quakesphere-data-report.txt").writeText(sb.toString())

        assertTrue("too few quakes parsed: ${cat.quakes.size}", cat.quakes.size > 2000)
        assertTrue("deepest is only ${cat.deepest?.depthKm} km", (cat.deepest?.depthKm ?: 0.0) > 600.0)
        assertTrue("tour has only ${tour.size} stops", tour.size >= 6)
    }
}
