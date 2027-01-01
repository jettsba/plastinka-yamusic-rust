package ru.plastinka.ui

import kotlin.test.Test
import kotlin.test.assertContentEquals

/** Сведение полос спектра к числу столбиков, которое помещается по ширине. */
class SpectrumTest {

    private val levels = floatArrayOf(0.1f, 0.9f, 0.2f, 0.3f, 0.8f, 0.4f)

    @Test
    fun neighboursMergeByTheLoudest() {
        assertContentEquals(floatArrayOf(0.9f, 0.3f, 0.8f), barLevels(levels, 3))
        // Не делится поровну: полосы не теряются и не считаются дважды.
        assertContentEquals(floatArrayOf(0.9f, 0.8f), barLevels(levels, 2))
        assertContentEquals(floatArrayOf(0.1f, 0.9f, 0.3f, 0.8f), barLevels(levels, 4))
    }

    @Test
    fun barsNeverOutnumberTheBands() {
        assertContentEquals(levels, barLevels(levels, 100))
        assertContentEquals(floatArrayOf(), barLevels(levels, 0))
        assertContentEquals(floatArrayOf(), barLevels(floatArrayOf(), 8))
    }
}
