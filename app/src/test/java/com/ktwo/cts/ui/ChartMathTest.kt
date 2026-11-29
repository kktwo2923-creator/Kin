package com.ktwo.cts.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartMathTest {
    @Test
    fun replacesNonFiniteWithPreviousValue() {
        val out = finiteOrPrevious(
            listOf(1f, Float.NaN, 3f, Float.POSITIVE_INFINITY, -2f, Float.NEGATIVE_INFINITY)
        )
        assertEquals(listOf(1f, 1f, 3f, 3f, -2f, -2f), out)
    }

    @Test
    fun leadingNonFiniteUsesFirstFinite() {
        // 开头没有「前一个有效值」时, 用整段第一个有效值回填。
        assertEquals(
            listOf(6f, 6f, 6f, 7f),
            finiteOrPrevious(listOf(Float.NaN, Float.NEGATIVE_INFINITY, 6f, 7f)),
        )
    }

    @Test
    fun allNonFiniteOrEmptyGivesEmptyList() {
        assertTrue(finiteOrPrevious(listOf(Float.NaN, Float.POSITIVE_INFINITY)).isEmpty())
        assertTrue(finiteOrPrevious(emptyList()).isEmpty())
    }

    @Test
    fun finiteSeriesIsUnchanged() {
        assertEquals(listOf(0f, 1.5f, -3f), finiteOrPrevious(listOf(0f, 1.5f, -3f)))
    }
}
