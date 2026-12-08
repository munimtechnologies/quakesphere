// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.geo

import com.munimtech.quakesphere.data.Catalog
import java.util.Locale
import kotlin.math.tan

/** One ready-made slice, summarised for the side-by-side view of all sinking plates. */
data class SlabRow(
    val name: String,
    /** Quakes in the slice at or above the magnitude filter. */
    val inSlice: Int,
    /** Of those, how many are at least [SlabCompare.TOP_KM] deep. */
    val deep: Int,
    /** The deepest of them, km (0 when there are none). */
    val deepestKm: Double,
    /** Straight-line fit through the deep quakes, or null when there are fewer than 8. */
    val fit: DipFit?,
    /** True when [fit] describes one sheet ([SheetRule]); only then is the slab drawn. */
    val sheet: Boolean,
    /** Compass direction the plate deepens towards, when [sheet]. */
    val direction: String?,
)

/**
 * All the ready-made slices side by side. Each sinking plate is drawn as its fitted straight line, started at a
 * common point where it reaches [TOP_KM] and run down to the slice's deepest quake, with distance and depth on one
 * scale, so the angles can be compared by eye. Only fits that pass [SheetRule] are drawn. Pure Kotlin, unit tested.
 */
object SlabCompare {
    /** Depth where the fits start (the same cut-off the dip fit uses). */
    const val TOP_KM = 70.0

    fun row(s: CrossSection, catalog: Catalog, minMag: Double): SlabRow {
        val pts = SectionMath.select(s, catalog.lats, catalog.lons, catalog.depths)
            .filter { catalog.quakes[it.index].mag >= minMag }
        val deep = pts.filter { it.depthKm >= TOP_KM }
        val fit = SectionMath.fitDip(pts, minDepthKm = TOP_KM)
        val sheet = fit != null && SheetRule.isSheet(fit)
        return SlabRow(
            name = s.name,
            inSlice = pts.size,
            deep = deep.size,
            deepestKm = deep.maxOfOrNull { it.depthKm } ?: 0.0,
            fit = fit,
            sheet = sheet,
            direction = if (fit != null && sheet) SectionMath.dipDirection(s, fit) else null,
        )
    }

    fun rows(catalog: Catalog, minMag: Double, sections: List<CrossSection> = Sections.presets): List<SlabRow> =
        sections.map { row(it, catalog, minMag) }

    /** The rows that are drawn (a real sheet), steepest first. */
    fun drawn(rows: List<SlabRow>): List<SlabRow> =
        rows.filter { it.sheet && it.fit != null }.sortedByDescending { it.fit!!.dipDeg }

    /** Horizontal distance (km) a plate dipping at [dipDeg] covers between [TOP_KM] and [depthKm]. */
    fun runKm(dipDeg: Double, depthKm: Double): Double {
        if (depthKm <= TOP_KM) return 0.0
        return (depthKm - TOP_KM) / tan(Math.toRadians(dipDeg.coerceIn(1.0, 89.9)))
    }

    /** The longest horizontal run among the drawn slabs, km (0 when none is drawn); sets the plot's scale. */
    fun widestRunKm(rows: List<SlabRow>): Double =
        drawn(rows).maxOfOrNull { runKm(it.fit!!.dipDeg, it.deepestKm) } ?: 0.0

    /** One sentence naming the steepest and the shallowest drawn slab, or null when fewer than two are drawn. */
    fun summary(rows: List<SlabRow>): String? {
        val d = drawn(rows)
        if (d.size < 2) return null
        val steep = d.first()
        val flat = d.last()
        return String.format(
            Locale.US,
            "Steepest here: %s, about %.0f°. Shallowest: %s, about %.0f°. These are straight-line averages through " +
                "catalogue depths; real slabs bend, and what sets each plate's angle is still being studied.",
            steep.name, steep.fit!!.dipDeg, flat.name, flat.fit!!.dipDeg,
        )
    }
}
