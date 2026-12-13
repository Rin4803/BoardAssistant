package com.rin4803.boardassistant.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisModeTest {
    @Test fun unknownOrMissingModeFallsBackToNormal() {
        assertEquals(AnalysisMode.DEFAULT_ID, AnalysisMode.forId(null).id)
        assertEquals(AnalysisMode.DEFAULT_ID, AnalysisMode.forId("not-a-mode").id)
    }

    @Test fun brilliantUsesMoreTimeAndLinesThanNormal() {
        val normal = AnalysisMode.forId("normal")
        val brilliant = AnalysisMode.forId("brilliant")
        assertTrue(brilliant.moveTimeMs > normal.moveTimeMs)
        assertTrue(brilliant.depth > normal.depth)
        assertTrue(brilliant.multiPv > normal.multiPv)
    }

    @Test fun bulletBrilliantHasTheShortestTimeBudget() {
        val bullet = AnalysisMode.forId("bullet_brilliant")
        assertTrue(AnalysisMode.profiles
            .filter { it.id != AnalysisMode.CUSTOM_ID }
            .all { bullet.moveTimeMs <= it.moveTimeMs })
        assertEquals(1, bullet.multiPv)
    }

    @Test fun everyProfileHasSafeEngineBounds() {
        AnalysisMode.profiles.forEach { profile ->
            assertTrue(profile.depth in 1..18)
            assertTrue(profile.multiPv in 1..3)
            assertTrue(profile.moveTimeMs in 250..15_000)
        }
    }
}
