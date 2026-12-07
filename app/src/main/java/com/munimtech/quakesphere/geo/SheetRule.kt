// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.geo

/**
 * When a fitted dip is worth showing.
 *
 * A straight line can be fitted through any 8 or more quakes deeper than 70 km, but it only describes a sinking
 * plate when those quakes line up on one sheet. In the bundled catalogue the fits through Tonga-Fiji and the
 * Andes explain most of the depth variation (R² 0.80 to 0.94 at M6.0+ and M6.3+). The Hindu Kush slice gives
 * R² 0.16 at M6.0+ and 0.32 at M6.3+, and its fitted direction flips from southwest to northeast between the two
 * filters: there the quakes form a steep, compact cluster, not a sheet a straight line can describe. Below
 * [MIN_R2] the cross-section window shows no dip and says why.
 */
object SheetRule {
    const val MIN_R2 = 0.5

    fun isSheet(fit: DipFit): Boolean = fit.r2 >= MIN_R2

    fun sheetOrNull(fit: DipFit?): DipFit? = fit?.takeIf { isSheet(it) }
}
