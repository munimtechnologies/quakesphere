// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.ui

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.munimtech.quakesphere.app.DebugBus
import com.munimtech.quakesphere.app.DebugCommand
import com.munimtech.quakesphere.audio.ReplayCues
import com.munimtech.quakesphere.data.Quake
import com.munimtech.quakesphere.data.QuakeRepository
import com.munimtech.quakesphere.geo.CrossSection
import com.munimtech.quakesphere.geo.DepthClass
import com.munimtech.quakesphere.geo.LatLon
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.geo.Sections
import com.munimtech.quakesphere.geo.SlabTours
import com.munimtech.quakesphere.scene.GlobeScene
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.Subwindow
import com.pico.spatial.ui.design.windows.Toolbar
import com.pico.spatial.ui.design.windows.ToolbarDefaults
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val DATE_FMT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'UTC'", Locale.US).withZone(ZoneOffset.UTC)
private val SHORT_DATE_FMT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US).withZone(ZoneOffset.UTC)

/**
 * The globe volume: the 3D scene (SpatialView) with a floating label on the selected quake, a side Subwindow
 * with the quake card and the controls, and a bottom Toolbar with the time replay and the live feed.
 * Cross-sections open in their own window (SectionWindow), which the user can place next to the globe.
 */
@Composable
fun GlobeScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val catalog = remember { QuakeRepository.loadBundled(context) }
    val state = remember { AppState(catalog) }
    val scene = remember { GlobeScene() }
    val scope = rememberCoroutineScope()

    // The floating label: a small 2D panel that the scene hangs above the selected quake, facing the viewer.
    val labelPanel = attachmentPanelComponent(size = panelSize(380.dp, 132.dp)) { QuakeLabel(state.selected) }

    val showSection: (CrossSection) -> Unit = { s ->
        SectionStore.section = s
        state.cutMode = false
        state.cutFirst = null
        try {
            navigator.openWindowContainer(SectionStore.WINDOW_ID)
        } catch (e: Exception) {
            Log.w("Quakesphere", "could not open the cross-section window", e)
        }
    }

    // Keep the shared store in step with what the globe shows.
    LaunchedEffect(state.liveMode, state.liveCatalog) {
        SectionStore.catalog = if (state.liveMode) state.liveCatalog ?: catalog else catalog
    }
    LaunchedEffect(state.minMag, state.liveMinMag, state.liveMode) {
        SectionStore.minMag = if (state.liveMode) state.liveMinMag else state.minMag
    }
    LaunchedEffect(state.selected) { SectionStore.selected = state.selected }
    LaunchedEffect(SectionStore.section) {
        val s = SectionStore.section
        scene.setCut(s)
        if (s != null) state.faceSection(s)
    }

    // Animation, filtering and replay-sound loop (main thread; entities are main-thread objects).
    LaunchedEffect(scene) {
        var last = System.nanoTime()
        var lastMin = -1f
        var lastCursor = -1L
        var lastLiveMin = -1f
        var lastLiveMode = false
        var lastVersion = -1
        var cueCursor = Long.MIN_VALUE
        var pushedCursor = Long.MIN_VALUE
        val pushStep = ((catalog.endMillis - catalog.startMillis) / 180L).coerceAtLeast(1L)
        while (isActive) {
            delay(33)
            val now = System.nanoTime()
            state.tick((now - last) / 1e9)
            last = now
            scene.setRotation(state.yaw, state.pitch)
            if (scene.version != lastVersion) {
                // Markers were (re)built: force the filters to run again.
                lastVersion = scene.version
                lastMin = -1f
                lastLiveMin = -1f
            }
            if (state.liveMode != lastLiveMode) {
                scene.setLiveMode(state.liveMode)
                lastLiveMode = state.liveMode
                lastMin = -1f
                lastLiveMin = -1f
            }
            if (!state.liveMode) {
                val c = state.cursorMillis()
                if (state.minMag != lastMin || c != lastCursor) {
                    scene.applyCatalogFilter(state.minMag.toDouble(), c)
                    lastMin = state.minMag
                    lastCursor = c
                    state.visibleCount = scene.visibleCatalogCount()
                }
                // Replay sound: every M7+ quake the cursor passed this frame rings from its own place.
                if (state.playing && state.soundOn && cueCursor != Long.MIN_VALUE) {
                    val passed = ReplayCues.between(catalog.times, cueCursor, c)
                    for (i in ReplayCues.audible(passed, catalog.mags, state.minMag.toDouble())) {
                        scene.playQuake(catalog.quakes[i])
                    }
                }
                cueCursor = if (state.playing) c else Long.MIN_VALUE
                // The cross-section window fills in with the replay (about 4 updates a second, not 30).
                if (abs(c - pushedCursor) >= pushStep || (c >= catalog.endMillis && pushedCursor != c)) {
                    SectionStore.cursorMillis = if (c >= catalog.endMillis) Long.MAX_VALUE else c
                    pushedCursor = c
                }
            } else {
                if (state.liveMinMag != lastLiveMin) {
                    scene.applyLiveFilter(state.liveMinMag.toDouble())
                    lastLiveMin = state.liveMinMag
                }
                if (SectionStore.cursorMillis != Long.MAX_VALUE) SectionStore.cursorMillis = Long.MAX_VALUE
                pushedCursor = Long.MIN_VALUE
                cueCursor = Long.MIN_VALUE
            }
        }
    }

    LaunchedEffect(state.exaggeration) { scene.applyExaggeration(state.exaggeration.toDouble()) }

    // Scripted commands for emulator tests and the demo recording (debug builds only).
    LaunchedEffect(scene) {
        DebugBus.commands.collect { c -> runCommand(c, state, scene, scope, showSection) }
    }

    Box(modifier = modifier) {
        SpatialView(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(scene) {
                    detectSpatialTapGesture(context, TargetEntity.any { e -> GlobeScene.isMarker(e) }) { v ->
                        val q = v.targetEntity?.let { scene.quakeOf(it) }
                        if (q != null) onQuakeTapped(q, state, scene, showSection)
                    }
                }
                .pointerInput(scene) {
                    detectSpatialDragGesture(
                        context = context,
                        targetedToEntity = TargetEntity.hit(scene.pedestal),
                        onDragStart = { _, _ -> state.autoSpin = false },
                        onDrag = { v -> state.userDrag(v.dragAmount.x, v.dragAmount.y) },
                    )
                }
                .pointerInput(scene) {
                    // Two hands: pinch apart or together to grow or shrink the globe.
                    detectSpatialScaleGesture(
                        context = context,
                        onScale = { v -> scene.setGlobeScale(scene.currentScale() * v.scaleValue) },
                    )
                },
            initial = { content, _ ->
                scene.setCatalog(catalog.quakes)
                scene.attachLabel(labelPanel)
                scene.loadSound(context)
                content.addEntity(scene.root)
                content.addEntity(scene.pedestal)
            },
        )
    }

    Subwindow { SidePanel(state, scene, showSection) }

    // cornerSize picks the basic Toolbar overload (the segmented overload also takes a single content lambda).
    Toolbar(cornerSize = ToolbarDefaults.CornerRadius) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!state.liveMode) {
                Button(onClick = {
                    if (state.playing) {
                        state.playing = false
                    } else {
                        state.startReplay()
                    }
                    scene.clearSelection()
                }) { Text(if (state.playing) "Pause" else "Replay 2000 to now") }
                Text("${state.replayYear}", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text("${state.visibleCount} quakes", fontSize = 16.sp)
            }
            Button(onClick = { toggleLive(state, scene, scope) }) {
                Text(if (state.liveMode) "Back to 2000-2026" else "Live: past 7 days")
            }
            if (state.liveStatus.isNotEmpty()) Text(state.liveStatus, fontSize = 14.sp)
        }
    }
}

private fun onQuakeTapped(q: Quake, state: AppState, scene: GlobeScene, showSection: (CrossSection) -> Unit) {
    scene.select(q)
    state.selected = q
    if (!state.cutMode) return
    val first = state.cutFirst
    if (first == null) {
        state.cutFirst = q
    } else {
        showSection(SectionMath.through("Your cut", LatLon(first.lat, first.lon), LatLon(q.lat, q.lon)))
    }
}

/** The floating label's content: magnitude, depth (in its depth colour), place and date. */
@Composable
private fun QuakeLabel(q: Quake?) {
    if (q == null) return
    val c = DepthClass.of(q.depthKm)
    Column(
        modifier = Modifier
            .background(Color(0.04f, 0.07f, 0.12f, 0.82f), RoundedCornerShape(18.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("M${fmt1(q.mag.toFloat())}", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("${q.depthKm.toInt()} km deep", fontSize = 18.sp, color = Color(c.r, c.g, c.b))
        }
        Text(shorten(q.place.ifEmpty { "Unnamed region" }, 38), fontSize = 15.sp, color = Color.White)
        Text(SHORT_DATE_FMT.format(Instant.ofEpochMilli(q.timeMillis)), fontSize = 13.sp, color = Color(0.75f, 0.8f, 0.88f, 1f))
    }
}

@Composable
private fun SidePanel(state: AppState, scene: GlobeScene, showSection: (CrossSection) -> Unit) {
    Column(
        modifier = Modifier.width(440.dp).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Quakesphere", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        val label = if (state.liveMode) state.liveCatalog?.label ?: "" else state.catalog.label
        Text(label, fontSize = 15.sp)

        HorizontalDivider()
        val q = state.selected
        if (q == null) {
            Text(
                "Tap a dot to read about that earthquake. Grab the base to turn the Earth; pinch with two hands to resize it.",
                fontSize = 16.sp,
            )
            Legend()
        } else {
            QuakeCard(q)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { state.faceQuake(q) }) { Text("Turn to it") }
                Button(onClick = {
                    showSection(SectionMath.around("Through M${fmt1(q.mag.toFloat())}", LatLon(q.lat, q.lon), 90.0))
                }) { Text("Slice here") }
                Button(onClick = { state.selected = null; scene.clearSelection() }) { Text("Clear") }
            }
        }

        HorizontalDivider()
        Text("Slice through a sinking plate", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        SlabTours.all.chunked(3).forEach { rowTours ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowTours.forEach { t ->
                    Button(onClick = {
                        state.goTo(t)
                        Sections.named(t.name)?.let(showSection)
                    }) { Text(t.name, fontSize = 14.sp) }
                }
            }
        }
        state.tour?.let { Text(it.blurb, fontSize = 15.sp) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Switch(checked = state.cutMode, onCheckedChange = { state.cutMode = it; state.cutFirst = null })
            Text(
                when {
                    !state.cutMode -> "Draw my own slice"
                    state.cutFirst == null -> "Tap the first quake of your slice"
                    else -> "Now tap the second quake"
                },
                fontSize = 15.sp,
            )
        }
        SectionStore.section?.let { s ->
            Button(onClick = {
                val mid = SectionMath.pointAt(s, 0.5)
                val az = SectionMath.bearingDeg(mid, s.b) + 30.0
                showSection(SectionMath.around(s.name, mid, az, SectionMath.lengthKm(s), s.halfWidthKm))
            }) { Text("Turn the slice 30°") }
        }

        HorizontalDivider()
        if (state.liveMode) {
            Text("Smallest magnitude shown: M${fmt1(state.liveMinMag)}", fontSize = 15.sp)
            Slider(value = state.liveMinMag, onValueChange = { state.liveMinMag = it }, valueRange = 2.5f..6.5f)
        } else {
            Text("Smallest magnitude shown: M${fmt1(state.minMag)}", fontSize = 15.sp)
            Slider(value = state.minMag, onValueChange = { state.minMag = it }, valueRange = 6.0f..8.0f)
        }
        Text("Depth stretch: ${fmt1(state.exaggeration)}x (1x = true scale)", fontSize = 15.sp)
        Slider(value = state.exaggeration, onValueChange = { state.exaggeration = it }, valueRange = 1f..5f)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Switch(checked = state.autoSpin, onCheckedChange = { state.autoSpin = it })
            Text("Slow spin", fontSize = 15.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Switch(checked = state.soundOn, onCheckedChange = { state.soundOn = it })
            Text("Replay sound: M7+ quakes ring from where they struck, deeper = lower", fontSize = 15.sp)
        }

        HorizontalDivider()
        Text(
            "Data: USGS ComCat (public domain). Made with AI agents working for MV2, Munim, Inc. Apache-2.0.",
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun QuakeCard(q: Quake) {
    val c = DepthClass.of(q.depthKm)
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("M${fmt1(q.mag.toFloat())}", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(q.place.ifEmpty { "Unnamed region" }, fontSize = 17.sp)
        Text(DATE_FMT.format(Instant.ofEpochMilli(q.timeMillis)), fontSize = 15.sp)
        Text("${q.depthKm.toInt()} km deep: ${c.label}", fontSize = 15.sp, color = Color(c.r, c.g, c.b))
        Text(c.blurb, fontSize = 14.sp)
        Text("USGS event ${q.id}", fontSize = 12.sp)
    }
}

@Composable
private fun Legend() {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        DepthClass.entries.forEach { c ->
            Text("● ${c.label}", fontSize = 15.sp, color = Color(c.r, c.g, c.b))
        }
        Text("The faint inner shell marks the 660 km boundary, below which earthquakes stop.", fontSize = 13.sp)
    }
}

private fun toggleLive(state: AppState, scene: GlobeScene, scope: CoroutineScope) {
    if (state.liveMode) {
        state.liveMode = false
        state.selected = null
        return
    }
    val cached = state.liveCatalog
    if (cached != null) {
        state.liveMode = true
        state.selected = null
        return
    }
    state.liveStatus = "Loading USGS feed..."
    scope.launch {
        val live = QuakeRepository.fetchLiveWeek()
        if (live == null) {
            state.liveStatus = "Live feed unavailable (offline?)"
        } else {
            scene.setLive(live.quakes)
            state.liveCatalog = live
            state.liveStatus = "${live.quakes.size} quakes this week"
            state.playing = false
            state.selected = null
            state.liveMode = true
        }
    }
}

private fun runCommand(
    c: DebugCommand,
    state: AppState,
    scene: GlobeScene,
    scope: CoroutineScope,
    showSection: (CrossSection) -> Unit,
) {
    when (c.cmd) {
        "select" -> scene.selectById(c.arg)?.let { state.selected = it; state.faceQuake(it) }
        "largest" -> state.catalog.largest?.let { scene.select(it); state.selected = it; state.faceQuake(it) }
        "deepest" -> state.catalog.deepest?.let { scene.select(it); state.selected = it; state.faceQuake(it) }
        "tour" -> SlabTours.all.firstOrNull { it.name.equals(c.arg, ignoreCase = true) }?.let { state.goTo(it) }
        "section" -> Sections.named(c.arg)?.let(showSection)
        "slicehere" -> state.selected?.let { q ->
            showSection(SectionMath.around("Through M${fmt1(q.mag.toFloat())}", LatLon(q.lat, q.lon), 90.0))
        }
        "cut" -> {
            // arg: "<usgs-id-1>,<usgs-id-2>": a slice through two catalogue quakes.
            val ids = c.arg.split(',').map { it.trim() }
            val p = state.catalog.quakes.firstOrNull { it.id == ids.getOrNull(0) }
            val q = state.catalog.quakes.firstOrNull { it.id == ids.getOrNull(1) }
            if (p != null && q != null) showSection(SectionMath.through("Your cut", LatLon(p.lat, p.lon), LatLon(q.lat, q.lon)))
        }
        "scale" -> c.arg.toFloatOrNull()?.let { scene.setGlobeScale(it) }
        "replay" -> state.startReplay()
        "pause" -> state.playing = false
        "live" -> toggleLive(state, scene, scope)
        "minmag" -> {
            val m = c.arg.toFloatOrNull()
            if (m != null) {
                if (state.liveMode) {
                    state.liveMinMag = m
                } else {
                    state.minMag = m
                }
            }
        }
        "stretch" -> c.arg.toFloatOrNull()?.let { state.exaggeration = it.coerceIn(1f, 5f) }
        "spin" -> state.autoSpin = c.arg != "off"
        "sound" -> state.soundOn = c.arg != "off"
        "clear" -> { state.selected = null; scene.clearSelection() }
    }
}

internal fun fmt1(v: Float): String = String.format(Locale.US, "%.1f", v)

/** Cuts [s] to at most [max] characters, ending with an ellipsis when it had to cut. */
internal fun shorten(s: String, max: Int): String = if (s.length <= max) s else s.take(max - 1).trimEnd() + "…"
