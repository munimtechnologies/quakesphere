// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.audio.ReplayCues
import com.munimtech.quakesphere.audio.Tones
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TonesTest {
    @Test
    fun depthBandsCoverZeroToSevenHundredKm() {
        assertEquals(0, Tones.band(0.0))
        assertEquals(0, Tones.band(-5.0))
        assertEquals(Tones.BANDS - 1, Tones.band(700.0))
        assertEquals(Tones.BANDS - 1, Tones.band(1000.0))
        assertEquals(4, Tones.band(350.0)) // 3.5 rounds up
        var prev = -1
        for (d in 0..700 step 10) {
            val b = Tones.band(d.toDouble())
            assertTrue(b >= prev)
            prev = b
        }
    }

    @Test
    fun deeperBandsAreLowerByEqualMusicalSteps() {
        assertEquals(1046.5, Tones.bandHz(0), 1e-9)
        assertEquals(1046.5 * 2.0.pow(-2.5), Tones.bandHz(Tones.BANDS - 1), 1e-9)
        val ratio = Tones.bandHz(1) / Tones.bandHz(0)
        for (b in 1 until Tones.BANDS) assertEquals(ratio, Tones.bandHz(b) / Tones.bandHz(b - 1), 1e-12)
        assertTrue(ratio < 1.0)
    }

    @Test
    fun volumeGrowsWithMagnitudeWithinRange() {
        assertEquals(0.3f, Tones.volume(6.0), 1e-6f)
        assertEquals(0.35f, Tones.volume(7.0), 1e-6f)
        assertEquals(1.0f, Tones.volume(9.5), 1e-6f)
        assertTrue(Tones.volume(8.0) > Tones.volume(7.5))
    }

    @Test
    fun pluckHasTheRightLengthPitchAndNoClicks() {
        val f = Tones.bandHz(0)
        val s = Tones.pluck(f)
        assertEquals(Tones.SAMPLE_RATE * 320 / 1000, s.size)
        assertEquals(0, s.first().toInt())
        assertEquals(0, s.last().toInt())
        val peak = s.maxOf { abs(it.toInt()) }
        assertTrue("peak $peak", peak > 0.3 * Short.MAX_VALUE && peak <= 0.6 * Short.MAX_VALUE + 1)
        // sin(x) + 0.3 sin(2x) = sin(x)(1 + 0.6 cos x) changes sign only where sin(x) does: 2 crossings per period.
        val n = 2000
        var crossings = 0
        var lastSign = 0
        for (i in 0 until n) {
            val v = s[i].toInt()
            if (v == 0) continue
            val sign = if (v > 0) 1 else -1
            if (lastSign != 0 && sign != lastSign) crossings++
            lastSign = sign
        }
        val expected = 2 * f * n / Tones.SAMPLE_RATE
        assertTrue("crossings $crossings vs $expected", abs(crossings - expected) <= 3)
    }

    @Test
    fun wavHeaderIsCanonicalPcm() {
        val samples = shortArrayOf(0, 1000, -1000, 32767, -32768)
        val w = Tones.wav(samples, 22050)
        assertEquals(44 + 2 * samples.size, w.size)
        val b = ByteBuffer.wrap(w).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(w, 0, 4, Charsets.US_ASCII))
        assertEquals(36 + 2 * samples.size, b.getInt(4))
        assertEquals("WAVE", String(w, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(w, 12, 4, Charsets.US_ASCII))
        assertEquals(16, b.getInt(16))
        assertEquals(1, b.getShort(20).toInt()) // PCM
        assertEquals(1, b.getShort(22).toInt()) // mono
        assertEquals(22050, b.getInt(24))
        assertEquals(44100, b.getInt(28))
        assertEquals(2, b.getShort(32).toInt())
        assertEquals(16, b.getShort(34).toInt())
        assertEquals("data", String(w, 36, 4, Charsets.US_ASCII))
        assertEquals(2 * samples.size, b.getInt(40))
        assertEquals(-32768, b.getShort(44 + 8).toInt())
    }

    @Test
    fun upperBoundAndBetweenFollowTheCursor() {
        val t = longArrayOf(10, 20, 20, 30)
        assertEquals(0, ReplayCues.upperBound(t, 5))
        assertEquals(1, ReplayCues.upperBound(t, 10))
        assertEquals(3, ReplayCues.upperBound(t, 20))
        assertEquals(4, ReplayCues.upperBound(t, 35))
        assertEquals(listOf(1, 2), ReplayCues.between(t, 10, 20).toList())
        assertTrue(ReplayCues.between(t, 20, 10).isEmpty()) // replay restarted: no burst of old quakes
        assertTrue(ReplayCues.between(t, 20, 20).isEmpty())
        assertTrue(ReplayCues.between(LongArray(0), 0, 100).isEmpty())
    }

    @Test
    fun audibleKeepsTheLargestFewInTimeOrder() {
        val mags = doubleArrayOf(6.5, 7.2, 8.1, 7.0, 7.5)
        assertEquals(listOf(1, 2, 4), ReplayCues.audible(0..4, mags, 6.3))
        assertEquals(listOf(2, 4), ReplayCues.audible(0..4, mags, 7.4))
        assertEquals(listOf(1, 2, 3, 4), ReplayCues.audible(0..4, mags, 6.0, max = 10))
        assertTrue(ReplayCues.audible(IntRange.EMPTY, mags, 6.0).isEmpty())
    }
}
