// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.app

import android.app.Application
import com.munimtech.quakesphere.mainApp
import com.pico.spatial.ui.foundation.dsl.launch

class QuakeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
