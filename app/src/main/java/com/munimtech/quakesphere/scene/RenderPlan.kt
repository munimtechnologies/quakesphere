// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.scene

/**
 * Pure planning for how the quake dots are drawn (no PICO SDK types, so it is unit-tested on the JVM).
 *
 * Why: PICO's own guideline for shared-space apps (spatial-sdk-guideline, reference/performance-budgets.md in
 * github.com/Pico-Developer/PICO-Intelligent-Plugins, read 2026-12-02) budgets about 30 active entities and about
 * 80 draw calls per frame at 90 fps. Up to v0.6 Quakesphere drew one entity per earthquake (about 3,800 for every
 * M6+ quake since 2000), each with its own collider and hover effect. From v0.7 the dots are drawn as GPU
 * instances (ModelComponent.meshInstances, MeshInstancesResource): one batch per depth colour and look, a few
 * draw calls in all, and only a small pool of invisible tap targets follows the largest dots on show.
 */
object RenderPlan {
    /** PICO's shared-space guideline: active entities per frame (practical guideline, not a hard limit). */
    const val SHARED_SPACE_ENTITY_BUDGET = 30

    /** PICO's shared-space guideline: draw calls per frame. */
    const val SHARED_SPACE_DRAW_CALL_BUDGET = 80

    /** Invisible tap targets that follow the dots on show (inside the open cut first, then the largest). */
    const val PICK_POOL = 200

    /** Looks per depth colour: normal and faded (outside an open cut). */
    const val LOOKS = 2

    /** Group key of a dot: one instanced batch per (depth class, look). */
    fun groupKey(depthClassOrdinal: Int, ghost: Boolean): Int = depthClassOrdinal * LOOKS + if (ghost) 1 else 0

    fun depthClassOf(groupKey: Int): Int = groupKey / LOOKS

    fun isGhost(groupKey: Int): Boolean = groupKey % LOOKS == 1

    /**
     * The dots that get a tap target: only those on show; the ones inside the open cut come first, then by
     * magnitude, largest first; ties by catalogue order. At most [k].
     */
    fun pickTargets(shown: BooleanArray, inCut: BooleanArray, mags: DoubleArray, k: Int): IntArray {
        if (k <= 0) return IntArray(0)
        val idx = ArrayList<Int>()
        for (i in shown.indices) if (shown[i] && i < mags.size) idx += i
        idx.sortWith(
            compareByDescending<Int> { it < inCut.size && inCut[it] }
                .thenByDescending { mags[it] }
                .thenBy { it }
        )
        val n = minOf(k, idx.size)
        return IntArray(n) { idx[it] }
    }

    /** Rough per-frame cost of one way of drawing the scene. */
    data class Cost(val entities: Int, val drawCalls: Int, val colliders: Int)

    /**
     * One entity, one draw call and one collider per dot shown (v0.6), plus the fixed scene
     * ([fixedEntities] entities of which [fixedDraws] draw).
     */
    fun entityMode(dotsShown: Int, cutDots: Int, fixedEntities: Int, fixedDraws: Int): Cost =
        Cost(
            entities = fixedEntities + dotsShown + cutDots,
            drawCalls = fixedDraws + dotsShown + cutDots,
            colliders = dotsShown + 1,
        )

    /**
     * One entity and one draw call per non-empty batch ([groups], including the cut outline), plus the tap
     * targets (entities with colliders, nothing drawn) and the fixed scene.
     */
    fun instancedMode(dotsShown: Int, groups: Int, fixedEntities: Int, fixedDraws: Int, pickPool: Int = PICK_POOL): Cost {
        val picks = minOf(pickPool, dotsShown)
        return Cost(
            entities = fixedEntities + groups + picks,
            drawCalls = fixedDraws + groups,
            colliders = picks + 1,
        )
    }
}
