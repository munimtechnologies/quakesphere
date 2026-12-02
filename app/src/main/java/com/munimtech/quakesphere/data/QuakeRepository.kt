// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.data

import android.content.Context
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Loads the bundled catalogue (works offline) and, on request, the live USGS 7-day feed. */
object QuakeRepository {
    private const val TAG = "QuakeRepository"

    /** Bundled at build time from the USGS FDSN event service: every M6+ earthquake since 2000. */
    const val BUNDLED_ASSET = "catalog_m6_2000_2026.csv"

    /** Public USGS summary feed: all M2.5+ earthquakes of the past 7 days, refreshed every minute. */
    const val LIVE_FEED_URL = "https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/2.5_week.csv"

    fun loadBundled(context: Context): Catalog =
        try {
            val text = context.assets.open(BUNDLED_ASSET).bufferedReader().use { it.readText() }
            val quakes = QuakeCsv.parse(text)
            Catalog(quakes, "Every M6+ earthquake since 2000 (USGS)")
        } catch (e: Exception) {
            Log.e(TAG, "bundled catalogue missing or unreadable", e)
            Catalog.EMPTY
        }

    /** Fetches the live feed; returns null on any network or parse failure (the app stays usable offline). */
    suspend fun fetchLiveWeek(): Catalog? =
        withContext(Dispatchers.IO) {
            try {
                val conn = URL(LIVE_FEED_URL).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 15000
                conn.setRequestProperty("User-Agent", "Quakesphere/0.3 (PICO OS 6 app)")
                try {
                    if (conn.responseCode != 200) return@withContext null
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    val quakes = QuakeCsv.parse(text)
                    if (quakes.isEmpty()) null else Catalog(quakes, "Live: M2.5+ in the past 7 days (USGS)")
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                Log.w(TAG, "live feed unavailable", e)
                null
            }
        }
}
