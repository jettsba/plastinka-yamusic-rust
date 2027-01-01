package ru.plastinka.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Прокрутка длинного переключателя к выбранному пункту. */
class SegmentedTest {

    @Test
    fun visibleItemDoesNotMoveTheRow() {
        assertNull(scrollToShow(value = 0, view = 300, from = 20f, to = 120f))
        assertNull(scrollToShow(value = 50, view = 300, from = 50f, to = 350f))
    }

    @Test
    fun hiddenItemIsBroughtWhole() {
        // Справа за краем: правый край пункта встаёт к краю ряда.
        assertEquals(120, scrollToShow(value = 0, view = 300, from = 320f, to = 420f))
        // Слева: левый край, но не дальше начала ряда.
        assertEquals(40, scrollToShow(value = 200, view = 300, from = 40f, to = 140f))
        assertEquals(0, scrollToShow(value = 200, view = 300, from = -16f, to = 90f))
        // Уже в начале, левее ехать некуда.
        assertNull(scrollToShow(value = 0, view = 300, from = -16f, to = 90f))
    }
}
