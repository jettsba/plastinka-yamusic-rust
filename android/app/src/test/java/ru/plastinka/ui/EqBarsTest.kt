package ru.plastinka.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Столбики «играет»: высота остаётся в поле и считается по своей паре скорости и фазы. */
class EqBarsTest {
    @Test
    fun heightStaysInsideField() {
        for (index in 0..2) {
            for (step in 0..400) {
                val h = eqBarHeight(index, step * 0.033)
                assertTrue("$index/$step: $h", h in 0.3f..1f)
            }
        }
    }

    @Test
    fun startFollowsPhase() {
        assertEquals(0.3f, eqBarHeight(0, 0.0), 0.001f)
        assertEquals(0.924f, eqBarHeight(1, 0.0), 0.001f)
        assertEquals(0.822f, eqBarHeight(2, 0.0), 0.001f)
    }

    @Test
    fun unknownBarIsEmpty() {
        assertEquals(0f, eqBarHeight(3, 1.0), 0f)
    }
}
