// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.munimtech.quakesphere.ui.GlobeScreen
import com.munimtech.quakesphere.ui.SectionStore
import com.munimtech.quakesphere.ui.SectionWindow
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize

/** Size of the globe volume; must match pico.spatial.windowcontainer.defaultsize in AndroidManifest.xml. */
private val VOLUME_SIZE = 1400.dp

/**
 * Two WindowContainers: the globe volume (the default one, configured in AndroidManifest.xml) and a planar
 * cross-section window that the globe opens on demand and the user can place beside it.
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer {
            PicoTheme {
                GlobeScreen(Modifier.windowConstraints(width = VOLUME_SIZE, height = VOLUME_SIZE, depth = VOLUME_SIZE))
            }
        }

        WindowContainer(
            id = SectionStore.WINDOW_ID,
            form = Form.Planar,
            defaultSize = WindowContainerSize(width = 1060.dp, height = 820.dp),
            enableMaterialBackground = true,
        ) {
            PicoTheme {
                SectionWindow(Modifier.windowConstraints(minWidth = 1060.dp, minHeight = 820.dp))
            }
        }
    }
