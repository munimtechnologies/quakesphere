// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.QuakeCsv
import com.munimtech.quakesphere.geo.CrossSection
import com.munimtech.quakesphere.geo.LatLon
import com.munimtech.quakesphere.geo.PlateGeoJson
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.tour.SliceSummary
import com.munimtech.quakesphere.tour.TourScript
import java.io.File
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs only when the build bundled the real USGS catalogue and the PB2002 boundaries (ci/build-headless.sh does).
 * Writes build/quakesphere-tour-report.txt and prints it (so it also lands in the JUnit XML):
 *  1. the guided tour exactly as the app now narrates it, with plate boundaries, at the default M6.3+ filter;
 *  2. a search for slices that show a sinking plate as a clean dipping line in three regions, to re-aim the
 *     Japan stop's slice (the current Japan-Kurils preset has too few quakes below 70 km to fit a dip at M6+).
 */
class TourReportTest {
    private data class Candidate(val region: String, val section: CrossSection, val azimuth: Double, val m60: SliceSummary, val m63: SliceSummary)

    @Test
    fun tourWithPlatesAndSliceSearch() {
        val qf = File("src/main/assets/catalog_m6_2000_2026.csv")
        val pf = File("src/main/assets/pb2002_boundaries.json")
        assumeTrue("bundled catalogue or plate boundaries not present; skipped", qf.exists() && pf.exists())
        val cat = Catalog(QuakeCsv.parse(qf.readText()), "USGS")
        val plates = PlateGeoJson.parse(pf.readText())
        val sb = StringBuilder()
        fun line(s: String) { sb.append(s).append('\n') }

        val started = System.nanoTime()
        val tour = TourScript.build(cat, minMag = 6.3, plates = plates)
        val ms = (System.nanoTime() - started) / 1e6
        line(String.format(Locale.US, "guided tour at M6.3+ with plate boundaries (%d stops, %.0f s; built in %.0f ms on this JVM):", tour.size, TourScript.totalSeconds(tour), ms))
        tour.forEachIndexed { i, s ->
            line(String.format(Locale.US, "  %d. [%s, %.0f s] %s", i + 1, s.id, s.seconds, s.title))
            line("     " + s.body)
            val what = listOfNotNull(
                s.select?.let { "select ${it.id}" },
                if (s.clearSelection) "clear selection" else null,
                s.face?.let { String.format(Locale.US, "face %.1f, %.1f", it.lat, it.lon) },
                s.section?.let { "slice ${it.name}" },
                s.startReplay.takeIf { it }?.let { "start replay" },
                s.spin?.let { if (it) "spin" else "no spin" },
            )
            line("     -> " + what.joinToString(", "))
        }
        val far = TourScript.farthestFromBoundaries(cat.quakes.filter { it.mag >= 6.3 }, plates)
        line("")
        line("farthest M6.3+ quake from any boundary: " + (far?.let {
            String.format(Locale.US, "%s %s M%.1f, %.0f km (nearest line %s)", it.quake.id, it.quake.place, it.quake.mag, it.nearest.distanceKm, it.nearest.boundary.name)
        } ?: "none"))

        // Slice search: centres on a grid, azimuths pointing from the trench towards the slab's deep end.
        data class Region(val name: String, val lats: List<Double>, val lons: List<Double>, val azimuths: List<Double>)
        val regions = listOf(
            Region("NE Japan", (36..44).map { it.toDouble() }, (136..142).map { it.toDouble() }, listOf(260.0, 275.0, 290.0, 305.0, 320.0)),
            Region("Izu-Bonin", (25..34).map { it.toDouble() }, (136..142).map { it.toDouble() }, listOf(240.0, 255.0, 270.0, 285.0, 300.0)),
            Region("Kurils", (42..50).map { it.toDouble() }, (142..154).map { it.toDouble() }, listOf(285.0, 300.0, 315.0, 330.0)),
        )
        line("")
        line("slice search (each slice 1,400 km long; dip fitted on quakes >= 70 km; ranked by r2 at M6.0+, n >= 12):")
        for (r in regions) {
            val found = ArrayList<Candidate>()
            for (lat in r.lats) for (lon in r.lons) for (az in r.azimuths) for (hw in listOf(150.0, 250.0)) {
                val s = SectionMath.around(String.format(Locale.US, "%s %.0fN %.0fE az%.0f w%.0f", r.name, lat, lon, az, hw), LatLon(lat, lon), az, 1400.0, hw)
                val m60 = TourScript.summarise(cat, s, 6.0)
                val f = m60.fit ?: continue
                if (f.n < 12) continue
                found += Candidate(r.name, s, az, m60, TourScript.summarise(cat, s, 6.3))
            }
            line("  ${r.name}: ${found.size} slices with a fit")
            found.sortedByDescending { it.m60.fit!!.r2 }.take(6).forEach { c ->
                val f = c.m60.fit!!
                val f63 = c.m63.fit
                line(
                    String.format(
                        Locale.US,
                        "    %-36s a=(%.2f, %.2f) b=(%.2f, %.2f)  M6.0+: n=%d deep n=%d deepest %.0f km dip %.1f deg %s r2 %.2f | M6.3+: %s",
                        c.section.name, c.section.a.lat, c.section.a.lon, c.section.b.lat, c.section.b.lon,
                        c.m60.count, f.n, c.m60.deepestKm, f.dipDeg, SectionMath.dipDirection(c.section, f), f.r2,
                        if (f63 == null) "no fit (n=${c.m63.count})" else String.format(Locale.US, "n=%d deep n=%d dip %.1f deg r2 %.2f", c.m63.count, f63.n, f63.dipDeg, f63.r2),
                    )
                )
            }
        }

        File("build").mkdirs()
        File("build/quakesphere-tour-report.txt").writeText(sb.toString())
        println(sb)

        assertTrue("no far stop in the tour", tour.any { it.id == "far" })
        assertTrue("far quake only ${far?.nearest?.distanceKm} km from a boundary", (far?.nearest?.distanceKm ?: 0.0) > 1000.0)
        assertTrue("tour lasts ${TourScript.totalSeconds(tour)} s; the demo video needs it at 110 s or less", TourScript.totalSeconds(tour) <= 110.0)
    }
}
