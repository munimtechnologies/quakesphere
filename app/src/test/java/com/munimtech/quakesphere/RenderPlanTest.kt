// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere

import com.munimtech.quakesphere.geo.DepthClass
import com.munimtech.quakesphere.scene.RenderPlan
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderPlanTest {
    @Test
    fun groupKeysAreDistinctAndInvertible() {
        val seen = HashSet<Int>()
        for (c in DepthClass.entries) {
            for (ghost in listOf(false, true)) {
                val k = RenderPlan.groupKey(c.ordinal, ghost)
                assertTrue("duplicate key $k", seen.add(k))
                assertEquals(c.ordinal, RenderPlan.depthClassOf(k))
                assertEquals(ghost, RenderPlan.isGhost(k))
            }
        }
        assertEquals(DepthClass.entries.size * RenderPlan.LOOKS, seen.size)
    }

    @Test
    fun picksOnlyShownDotsLargestFirst() {
        val shown = booleanArrayOf(true, false, true, true, true)
        val inCut = BooleanArray(5)
        val mags = doubleArrayOf(6.1, 9.0, 7.5, 6.8, 7.5)
        // Index 1 is the largest but hidden; 2 and 4 tie, catalogue order breaks the tie.
        assertArrayEquals(intArrayOf(2, 4, 3), RenderPlan.pickTargets(shown, inCut, mags, 3))
    }

    @Test
    fun dotsInsideTheCutComeFirst() {
        val shown = BooleanArray(4) { true }
        val inCut = booleanArrayOf(false, true, false, true)
        val mags = doubleArrayOf(8.0, 6.0, 7.0, 6.5)
        assertArrayEquals(intArrayOf(3, 1, 0), RenderPlan.pickTargets(shown, inCut, mags, 3))
    }

    @Test
    fun pickPoolNeverExceedsWhatIsShown() {
        val shown = booleanArrayOf(true, false, false)
        assertArrayEquals(intArrayOf(0), RenderPlan.pickTargets(shown, BooleanArray(3), doubleArrayOf(6.0, 6.0, 6.0), 10))
        assertEquals(0, RenderPlan.pickTargets(shown, BooleanArray(3), doubleArrayOf(6.0, 6.0, 6.0), 0).size)
        assertEquals(0, RenderPlan.pickTargets(BooleanArray(0), BooleanArray(0), DoubleArray(0), 5).size)
    }

    @Test
    fun instancingFitsTheDrawCallBudgetWhereEntitiesDoNot() {
        val shown = 3800
        val entities = RenderPlan.entityMode(shown, cutDots = 92, fixedEntities = 16, fixedDraws = 5)
        val batches = RenderPlan.instancedMode(shown, groups = DepthClass.entries.size * RenderPlan.LOOKS + 1, fixedEntities = 16, fixedDraws = 5)
        assertFalse(entities.drawCalls <= RenderPlan.SHARED_SPACE_DRAW_CALL_BUDGET)
        assertTrue(batches.drawCalls <= RenderPlan.SHARED_SPACE_DRAW_CALL_BUDGET)
        assertEquals(RenderPlan.PICK_POOL + 1, batches.colliders)
        assertTrue(batches.entities < entities.entities / 10)
    }
}
