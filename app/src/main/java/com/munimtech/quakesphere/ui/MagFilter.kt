// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.ui

/**
 * Turns a magnitude slider value into the threshold the filters compare against.
 *
 * Why: the sliders hold Float values, while catalogue magnitudes are Doubles parsed from USGS text ("6.3").
 * 6.3f widened to Double is 6.300000190734863, which is larger than the Double 6.3, so up to v0.10.0 every quake
 * rated exactly M6.3 was hidden at the app's own default setting "M6.3 and larger" (427 of the 1,957 M6.3+
 * quakes in the 2000-2026 catalogue). The same happened at M6.4, M6.8, M6.9, M7.3 and other settings whose
 * Float rounds up. [threshold] returns the Double nearest the slider's two-decimal value, so "M6.3" keeps every
 * quake of magnitude 6.3 and the numbers on the panels match the dots.
 */
object MagFilter {
    fun threshold(slider: Float): Double = Math.round(slider.toDouble() * 100.0) / 100.0
}
