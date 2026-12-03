// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.data

import android.content.Context
import android.util.Log
import com.munimtech.quakesphere.geo.PlateBoundary
import com.munimtech.quakesphere.geo.PlateGeoJson

/**
 * The plate boundaries bundled with the app: PB2002 (Bird 2003) as GeoJSON from github.com/fraxen/tectonicplates
 * (ODC-By 1.0; credit Hugo Ahlenius, Nordpil and Peter Bird), fetched into the assets at build time by
 * ci/build-headless.sh. If the file is missing or unreadable the app simply shows no boundaries.
 */
object PlateRepository {
    private const val TAG = "PlateRepository"
    const val BUNDLED_ASSET = "pb2002_boundaries.json"

    /** Credit line required by the data's licence (ODC-By 1.0). */
    const val CREDIT = "Plate boundaries: PB2002, Bird (2003), GeoJSON by Hugo Ahlenius, Nordpil and Peter Bird (ODC-By 1.0)."

    fun loadBundled(context: Context): List<PlateBoundary> =
        try {
            val text = context.assets.open(BUNDLED_ASSET).bufferedReader().use { it.readText() }
            PlateGeoJson.parse(text).also { Log.i(TAG, "plate boundaries: ${it.size} lines") }
        } catch (e: Exception) {
            Log.w(TAG, "bundled plate boundaries missing or unreadable; none shown", e)
            emptyList()
        }
}
