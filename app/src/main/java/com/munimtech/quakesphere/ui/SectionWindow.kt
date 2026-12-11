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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.munimtech.quakesphere.geo.DepthClass
import com.munimtech.quakesphere.geo.GlobeMath
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.geo.SheetRule
import com.munimtech.quakesphere.ui.SectionPlot.PLOT_H_DP
import com.munimtech.quakesphere.ui.SectionPlot.PLOT_W_DP
import com.pico.spatial.ui.design.Text
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Fixed plot geometry, so labels (Compose Text, in dp) and drawing (pixels) share one scale. */
object SectionPlot {
    const val PLOT_W_DP = 980f
    const val PLOT_H_DP = 470f
    const val FLOOR_KM = 720.0

    /** dp per km. Distance and depth use the SAME scale, so the dip you see is the true dip. */
    fun kmToDp(lengthKm: Double): Float = minOf(PLOT_W_DP / lengthKm.toFloat(), PLOT_H_DP / FLOOR_KM.toFloat())
}

/**
 * The cross-section window: every quake within the slice, drawn by distance along the cut (left to right)
 * and depth (top to bottom) at true scale, with a fitted line through the quakes deeper than 70 km and the
 * plate's average dip. It follows SectionStore, so it updates when the user picks a new slice on the globe,
 * and during a replay it fills in with time, so the plate's outline grows quake by quake.
 */
@Composable
fun SectionWindow(modifier: Modifier = Modifier) {
    if (SlabCompareStore.on) {
        SlabCompareView(modifier)
        return
    }
    val s = SectionStore.section
    Column(modifier = modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (s == null) {
            Text("Cross-section", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Pick a sinking plate on the globe's side panel, or draw your own slice between two quakes.", fontSize = 17.sp)
            return@Column
        }
        val catalog = SectionStore.catalog
        val minMag = SectionStore.minMag
        val cursor = SectionStore.cursorMillis
        val inSlice = remember(s, catalog, minMag) {
            SectionMath.select(s, catalog.lats, catalog.lons, catalog.depths)
                .filter { catalog.quakes[it.index].mag >= MagFilter.threshold(minMag) }
        }
        val points = remember(inSlice, cursor) {
            if (cursor == Long.MAX_VALUE) inSlice else inSlice.filter { catalog.quakes[it.index].timeMillis <= cursor }
        }
        val rawFit = remember(points) { SectionMath.fitDip(points) }
        val fit = SheetRule.sheetOrNull(rawFit)
        val lengthKm = remember(s) { SectionMath.lengthKm(s) }
        val k = SectionPlot.kmToDp(lengthKm)
        val selectedId = SectionStore.selected?.id

        Text(s.name, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(
            "${fmtInt(lengthKm)} km long, quakes within ${fmtInt(s.halfWidthKm)} km of the line, " +
                "M${fmt1(minMag)} and larger" +
                (if (cursor == Long.MAX_VALUE) "" else ", up to ${yearOf(cursor)}") +
                ". Distance and depth share one scale.",
            fontSize = 15.sp,
        )

        Box(
            modifier = Modifier
                .size(PLOT_W_DP.dp, PLOT_H_DP.dp)
                .drawBehind {
                    val px = size.width / PLOT_W_DP // pixels per dp
                    fun x(alongKm: Double) = (alongKm * k * px).toFloat()
                    fun y(depthKm: Double) = (depthKm * k * px).toFloat()
                    val grid = Color(1f, 1f, 1f, 0.14f)
                    // Surface and depth grid every 100 km.
                    drawLine(Color(1f, 1f, 1f, 0.6f), Offset(0f, 0f), Offset(x(lengthKm), 0f), strokeWidth = 2f * px)
                    var d = 100.0
                    while (d <= SectionPlot.FLOOR_KM) {
                        drawLine(grid, Offset(0f, y(d)), Offset(x(lengthKm), y(d)), strokeWidth = 1f * px)
                        d += 100.0
                    }
                    // The 660 km boundary, where earthquakes stop.
                    drawLine(
                        Color(0.62f, 0.62f, 1f, 0.75f),
                        Offset(0f, y(GlobeMath.D660_KM)),
                        Offset(x(lengthKm), y(GlobeMath.D660_KM)),
                        strokeWidth = 1.5f * px,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f * px, 8f * px)),
                    )
                    // Fitted slab line, drawn only across the depth range it was fitted on.
                    if (fit != null) {
                        val deep = points.filter { it.depthKm >= 70.0 }
                        val x0 = deep.minOf { it.alongKm }
                        val x1 = deep.maxOf { it.alongKm }
                        drawLine(
                            Color(1f, 1f, 1f, 0.8f),
                            Offset(x(x0), y(fit.interceptKm + fit.slope * x0)),
                            Offset(x(x1), y(fit.interceptKm + fit.slope * x1)),
                            strokeWidth = 2f * px,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * px, 6f * px)),
                        )
                    }
                    for (p in points) {
                        val q = catalog.quakes[p.index]
                        val c = DepthClass.of(q.depthKm)
                        val r = (3f + 2.2f * max(0f, (q.mag - 5.5).toFloat())) * px
                        val center = Offset(x(p.alongKm), y(p.depthKm))
                        drawCircle(Color(c.r, c.g, c.b, 0.9f), radius = r, center = center)
                        if (q.id == selectedId) {
                            drawCircle(Color.White, radius = r + 6f * px, center = center, style = Stroke(width = 2f * px))
                        }
                    }
                },
        ) {
            // Depth labels on the left edge.
            for (dKm in listOf(0, 200, 400, 660)) {
                Text(
                    if (dKm == 660) "660 km boundary" else "$dKm km",
                    fontSize = 12.sp,
                    modifier = Modifier.offset(x = 6.dp, y = (dKm * k + 4f).dp),
                )
            }
        }
        Text(
            "Left edge: start of the cut (the ocean-trench side for the ready-made plates). " +
                "Right edge: ${fmtInt(lengthKm)} km along.",
            fontSize = 12.sp,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Stat("${points.size}", "quakes in the slice")
            Stat(points.maxOfOrNull { it.depthKm }?.let { "${fmtInt(it)} km" } ?: "-", "deepest")
            if (fit != null) {
                Stat("${fmtInt(fit.dipDeg)}°", "average dip, towards the ${SectionMath.dipDirection(s, fit)}")
            }
        }
        Text(
            if (fit != null) {
                "The dashed line is a straight fit through the ${fit.n} quakes deeper than 70 km " +
                    "(R² ${String.format(Locale.US, "%.2f", fit.r2)}). Real slabs bend, so treat the dip as an average."
            } else {
                if (rawFit != null) {
                    "The ${rawFit.n} quakes deeper than 70 km here do not line up in one sheet " +
                        "(R² ${String.format(Locale.US, "%.2f", rawFit.r2)}), so no dip is shown. Real slabs can bend, tear " +
                        "or hang almost straight down; try a shorter slice or draw your own cut."
                } else {
                    "Fewer than 8 quakes deeper than 70 km here, so no dip is fitted. Lower the magnitude filter or widen the slice."
                }
            },
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        Text(label, fontSize = 13.sp)
    }
}

private fun fmtInt(v: Double): String = String.format(Locale.US, "%,d", v.roundToInt())

private fun yearOf(millis: Long): Int = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).year
