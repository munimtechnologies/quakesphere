// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.data

import java.time.Instant

/** One earthquake from the USGS ComCat catalogue (public domain). Pure Kotlin: no Android or SDK types. */
data class Quake(
    val id: String,
    val timeMillis: Long,
    val lat: Double,
    val lon: Double,
    val depthKm: Double,
    val mag: Double,
    val place: String,
)

/** A parsed catalogue plus its time span. Quakes are sorted by time (QuakeCsv.parse guarantees it). */
class Catalog(val quakes: List<Quake>, val label: String) {
    val startMillis: Long = quakes.minOfOrNull { it.timeMillis } ?: 0L
    val endMillis: Long = quakes.maxOfOrNull { it.timeMillis } ?: 0L
    val deepest: Quake? = quakes.maxByOrNull { it.depthKm }
    val largest: Quake? = quakes.maxByOrNull { it.mag }

    /** Column arrays for fast cross-section selection and replay lookups. */
    val lats: DoubleArray by lazy { DoubleArray(quakes.size) { quakes[it].lat } }
    val lons: DoubleArray by lazy { DoubleArray(quakes.size) { quakes[it].lon } }
    val depths: DoubleArray by lazy { DoubleArray(quakes.size) { quakes[it].depthKm } }
    val times: LongArray by lazy { LongArray(quakes.size) { quakes[it].timeMillis } }
    val mags: DoubleArray by lazy { DoubleArray(quakes.size) { quakes[it].mag } }

    companion object {
        val EMPTY = Catalog(emptyList(), "no data")
    }
}

/**
 * Parser for the CSV format served by the USGS FDSN event service and the USGS summary feeds
 * (header: time,latitude,longitude,depth,mag,magType,...,id,updated,place,type,...).
 * Columns are located by header name, so extra or reordered columns are fine.
 * Rows that are not earthquakes or lack a position, depth or magnitude are skipped.
 */
object QuakeCsv {
    fun parse(text: String): List<Quake> {
        val lines = text.lineSequence().filter { it.isNotBlank() }.iterator()
        if (!lines.hasNext()) return emptyList()
        val header = splitCsvLine(lines.next().removePrefix("﻿")).map { it.trim() }
        fun col(name: String) = header.indexOf(name)
        val iTime = col("time")
        val iLat = col("latitude")
        val iLon = col("longitude")
        val iDepth = col("depth")
        val iMag = col("mag")
        val iId = col("id")
        val iPlace = col("place")
        val iType = col("type")
        if (iTime < 0 || iLat < 0 || iLon < 0 || iDepth < 0 || iMag < 0) return emptyList()

        val out = ArrayList<Quake>()
        while (lines.hasNext()) {
            val f = splitCsvLine(lines.next())
            fun at(i: Int) = if (i in f.indices) f[i] else ""
            if (iType >= 0 && at(iType).isNotEmpty() && at(iType) != "earthquake") continue
            val lat = at(iLat).toDoubleOrNull() ?: continue
            val lon = at(iLon).toDoubleOrNull() ?: continue
            val depth = at(iDepth).toDoubleOrNull() ?: continue
            val mag = at(iMag).toDoubleOrNull() ?: continue
            val t = parseTime(at(iTime)) ?: continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            out += Quake(
                id = at(iId).ifEmpty { "row${out.size}" },
                timeMillis = t,
                lat = lat,
                lon = lon,
                depthKm = depth.coerceAtLeast(0.0),
                mag = mag,
                place = at(iPlace),
            )
        }
        out.sortBy { it.timeMillis }
        return out
    }

    fun parseTime(s: String): Long? =
        try {
            Instant.parse(s.trim()).toEpochMilli()
        } catch (e: Exception) {
            null
        }

    /** RFC 4180-style split: commas inside double quotes are kept; "" inside quotes is a quote. */
    fun splitCsvLine(line: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                inQuotes && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> {
                    sb.append('"'); i++
                }
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> {
                    out += sb.toString(); sb.setLength(0)
                }
                c == '\r' && !inQuotes -> {}
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString()
        return out
    }
}
