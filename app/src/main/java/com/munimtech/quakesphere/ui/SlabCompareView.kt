// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.munimtech.quakesphere.geo.GlobeMath
import com.munimtech.quakesphere.geo.Sections
import com.munimtech.quakesphere.geo.SlabCompare
import com.munimtech.quakesphere.geo.SlabRow
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import java.util.Locale
import kotlin.math.max

/** Whether the cross-section window shows all ready-made slices side by side instead of one slice. */
object SlabCompareStore {
    var on by mutableStateOf(false)
}

/** Plot geometry of the side-by-side view (dp); distance and depth share one scale. */
object SlabComparePlot {
    const val W_DP = 980f
    const val H_DP = 330f
    const val FLOOR_KM = 720.0
    /** Where the lines start, leaving room for the depth labels. */
    const val X0_DP = 130f

    fun kmToDp(widestRunKm: Double): Float =
        minOf((W_DP - X0_DP - 40f) / max(widestRunKm, 200.0).toFloat(), H_DP / FLOOR_KM.toFloat())
}

private val SLAB_COLORS = listOf(
    Color(1f, 0.55f, 0.35f, 1f),
    Color(0.45f, 0.8f, 1f, 1f),
    Color(0.6f, 1f, 0.55f, 1f),
    Color(1f, 0.85f, 0.35f, 1f),
    Color(0.85f, 0.6f, 1f, 1f),
)

/** One colour per ready-made slice, the same in the plot and its legend. */
private fun slabColor(name: String): Color {
    val i = Sections.presets.indexOfFirst { it.name == name }
    return if (i < 0) Color.White else SLAB_COLORS[i % SLAB_COLORS.size]
}

/**
 * Shown in the cross-section window instead of a single slice while [SlabCompareStore.on]: every ready-made
 * sinking plate as its fitted line from one starting point, at true scale, with a legend that says why a slice is
 * not drawn (too few deep quakes, or no single sheet). Buttons go back to one slice.
 */
@Composable
fun SlabCompareView(modifier: Modifier = Modifier) {
    val catalog = SectionStore.catalog
    val minMag = SectionStore.minMag
    val rows = remember(catalog, minMag) { SlabCompare.rows(catalog, MagFilter.threshold(minMag)) }
    val drawn = remember(rows) { SlabCompare.drawn(rows) }
    val k = SlabComparePlot.kmToDp(SlabCompare.widestRunKm(rows))

    Column(modifier = modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Sinking plates side by side", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(
            "Each line is one ready-made slice's straight fit through its quakes deeper than 70 km (M" +
                String.format(Locale.US, "%.1f", minMag) + " and larger), started at the same point and drawn " +
                "down to the slice's deepest quake. Across and down share one scale, so each angle is the plate's " +
                "average dip.",
            fontSize = 15.sp,
        )
        Box(
            modifier = Modifier
                .size(SlabComparePlot.W_DP.dp, SlabComparePlot.H_DP.dp)
                .drawBehind {
                    val px = size.width / SlabComparePlot.W_DP // pixels per dp
                    fun x(km: Double) = (km * k * px).toFloat()
                    fun y(km: Double) = (km * k * px).toFloat()
                    val x0 = SlabComparePlot.X0_DP * px
                    val grid = Color(1f, 1f, 1f, 0.14f)
                    drawLine(Color(1f, 1f, 1f, 0.6f), Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 2f * px)
                    var d = 100.0
                    while (d <= SlabComparePlot.FLOOR_KM) {
                        drawLine(grid, Offset(0f, y(d)), Offset(size.width, y(d)), strokeWidth = 1f * px)
                        d += 100.0
                    }
                    drawLine(
                        Color(0.62f, 0.62f, 1f, 0.75f),
                        Offset(0f, y(GlobeMath.D660_KM)),
                        Offset(size.width, y(GlobeMath.D660_KM)),
                        strokeWidth = 1.5f * px,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f * px, 8f * px)),
                    )
                    for (r in drawn) {
                        val fit = r.fit ?: continue
                        val c = slabColor(r.name)
                        val end = Offset(x0 + x(SlabCompare.runKm(fit.dipDeg, r.deepestKm)), y(r.deepestKm))
                        drawLine(c, Offset(x0, y(SlabCompare.TOP_KM)), end, strokeWidth = 4f * px)
                        drawCircle(c, radius = 6f * px, center = end)
                    }
                    drawCircle(Color.White, radius = 5f * px, center = Offset(x0, y(SlabCompare.TOP_KM)))
                },
        ) {
            for (dKm in listOf(0, 200, 400, 660)) {
                Text(
                    if (dKm == 660) "660 km boundary" else "$dKm km",
                    fontSize = 12.sp,
                    modifier = Modifier.offset(x = 6.dp, y = (dKm * k + 4f).dp),
                )
            }
        }
        for (r in rows) {
            Text(legendLine(r), fontSize = 14.sp, color = slabColor(r.name))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (s in Sections.presets) {
                Button(onClick = {
                    SectionStore.section = s
                    SlabCompareStore.on = false
                }) { Text(s.name, fontSize = 14.sp) }
            }
        }
        Text(
            SlabCompare.summary(rows)
                ?: "Fewer than two slices hold one sheet of deep quakes at this magnitude; lower the filter to compare them.",
            fontSize = 13.sp,
        )
    }
}

private fun legendLine(r: SlabRow): String {
    val fit = r.fit
    return when {
        fit == null -> "${r.name}: ${r.inSlice} quakes, ${r.deep} deeper than 70 km, too few for a fit (not drawn)"
        !r.sheet -> String.format(
            Locale.US, "%s: %d deep quakes that do not line up in one sheet (R² %.2f), not drawn", r.name, fit.n, fit.r2,
        )
        else -> String.format(
            Locale.US, "%s: about %.0f° towards the %s, %d quakes from 70 to %,.0f km deep (R² %.2f)",
            r.name, fit.dipDeg, r.direction ?: "?", fit.n, r.deepestKm, fit.r2,
        )
    }
}
