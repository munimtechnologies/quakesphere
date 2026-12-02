// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The replay's sound: each large quake plays a short struck tone from its own place on the globe, pitched by
 * depth (shallow = high, deep = low), so a sinking plate sounds like a falling run of notes. The tones are
 * synthesised here (no audio files to license) and written as 16-bit mono WAV. Pure Kotlin, unit tested.
 */
object Tones {
    const val SAMPLE_RATE = 22050
    const val BANDS = 8
    const val MAX_DEPTH_KM = 700.0

    /** Pitch of the shallowest band (C6) and how many octaves the full 0-700 km range falls. */
    const val TOP_HZ = 1046.5
    const val OCTAVES = 2.5

    /** Depth band 0 (surface) .. BANDS-1 (700 km and deeper). */
    fun band(depthKm: Double): Int =
        (depthKm.coerceIn(0.0, MAX_DEPTH_KM) / MAX_DEPTH_KM * (BANDS - 1)).roundToInt()

    /** Frequency of a band: falls evenly in octaves (log pitch) from TOP_HZ. */
    fun bandHz(band: Int): Double = TOP_HZ * 2.0.pow(-OCTAVES * band.coerceIn(0, BANDS - 1) / (BANDS - 1))

    /** Playback volume for a quake: M7 is clearly audible, M8+ is full volume. */
    fun volume(mag: Double): Float = (0.35 + 0.3 * (mag - 7.0)).coerceIn(0.3, 1.0).toFloat()

    /**
     * A short struck tone: the fundamental plus a soft octave partial, a 4 ms attack, an exponential decay,
     * and a 4 ms fade at the end so it never clicks.
     */
    fun pluck(freqHz: Double, ms: Int = 320, sampleRate: Int = SAMPLE_RATE, peak: Double = 0.6): ShortArray {
        val n = sampleRate * ms / 1000
        val ramp = (sampleRate * 0.004).toInt().coerceAtLeast(1)
        val tau = ms / 1000.0 / 5.0
        return ShortArray(n) { i ->
            val t = i.toDouble() / sampleRate
            val attack = if (i < ramp) i.toDouble() / ramp else 1.0
            val release = ((n - 1 - i).toDouble() / ramp).coerceAtMost(1.0)
            val env = attack * release * exp(-t / tau)
            val s = (sin(2 * PI * freqHz * t) + 0.3 * sin(4 * PI * freqHz * t)) / 1.3
            (s * env * peak * Short.MAX_VALUE).roundToInt().coerceIn(-32768, 32767).toShort()
        }
    }

    /** A canonical 44-byte-header PCM WAV file (mono, 16-bit, little-endian). */
    fun wav(samples: ShortArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val dataLen = samples.size * 2
        val b = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray(Charsets.US_ASCII))
        b.putInt(36 + dataLen)
        b.put("WAVE".toByteArray(Charsets.US_ASCII))
        b.put("fmt ".toByteArray(Charsets.US_ASCII))
        b.putInt(16) // PCM fmt chunk size
        b.putShort(1.toShort()) // PCM
        b.putShort(1.toShort()) // mono
        b.putInt(sampleRate)
        b.putInt(sampleRate * 2) // byte rate
        b.putShort(2.toShort()) // block align
        b.putShort(16.toShort()) // bits per sample
        b.put("data".toByteArray(Charsets.US_ASCII))
        b.putInt(dataLen)
        for (s in samples) b.putShort(s)
        return b.array()
    }
}

/** Which quakes the replay should sound as the time cursor moves. Pure Kotlin, unit tested. */
object ReplayCues {
    /** Smallest magnitude that makes a sound (M7+: about 15 a year, so the replay stays musical, not noisy). */
    const val MIN_SOUND_MAG = 7.0

    /** First index whose time is strictly after [x], in an ascending array. */
    fun upperBound(times: LongArray, x: Long): Int {
        var lo = 0
        var hi = times.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (times[mid] <= x) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** Indices of quakes with from < time <= to (times ascending); empty when the cursor did not move forward. */
    fun between(times: LongArray, from: Long, to: Long): IntRange =
        if (to <= from) IntRange.EMPTY else upperBound(times, from) until upperBound(times, to)

    /**
     * The quakes in [range] that should sound: magnitude >= max([minMag], MIN_SOUND_MAG); if more than [max]
     * qualify in one frame, the largest win. Returned in time order.
     */
    fun audible(range: IntRange, mags: DoubleArray, minMag: Double, max: Int = 3): List<Int> {
        val floor = maxOf(minMag, MIN_SOUND_MAG)
        val hits = range.filter { mags[it] >= floor }
        if (hits.size <= max) return hits
        return hits.sortedByDescending { mags[it] }.take(max).sorted()
    }
}
