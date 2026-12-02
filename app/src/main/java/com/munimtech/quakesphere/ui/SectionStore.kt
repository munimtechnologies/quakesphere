// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.Quake
import com.munimtech.quakesphere.geo.CrossSection

/**
 * State shared between the globe volume and the separate cross-section window. Both WindowContainers
 * run in the same process and compose on the main thread, so plain Compose state is enough.
 */
object SectionStore {
    /** WindowContainer id of the cross-section window (declared in Main.kt). */
    const val WINDOW_ID = "section"

    /** The slice being shown, or null before the user has chosen one. */
    var section by mutableStateOf<CrossSection?>(null)

    /** The catalogue the globe is showing (bundled history or the live week). */
    var catalog by mutableStateOf(Catalog.EMPTY)

    /** Smallest magnitude shown on the globe; the slice uses the same filter. */
    var minMag by mutableStateOf(6.0f)

    /** The quake selected on the globe, highlighted in the slice too. */
    var selected by mutableStateOf<Quake?>(null)

    /** Replay time cursor (epoch ms); the slice only shows quakes up to it, so it fills in during a replay. */
    var cursorMillis by mutableStateOf(Long.MAX_VALUE)
}
