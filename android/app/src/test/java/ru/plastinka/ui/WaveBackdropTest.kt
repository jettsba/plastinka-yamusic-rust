package ru.plastinka.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Числа фона «Моей волны»: время, пульс, доля волны по ширине. */
class WaveBackdropTest {

    @Test
    fun longGapDoesNotJump() {
        val clock = WaveClock()
        clock.advance(dt = 30f, energy = 0f)
        // После сна фон продолжает с того же места, а не через полминуты.
        assertEquals(0.064f, clock.time, 0.0001f)
        clock.advance(dt = -1f, energy = 0f)
        assertEquals(0.064f, clock.time, 0.0001f)
    }

    @Test
    fun pulseFollowsEnergySmoothly() {
        val clock = WaveClock()
        clock.advance(0.033f, 1f)
        assertTrue(clock.pulse in 0.1f..0.2f, "${clock.pulse}")
        repeat(100) { clock.advance(0.033f, 1f) }
        assertEquals(1f, clock.pulse, 0.01f)
    }

    @Test
    fun energyIsTheMeanOfBasses() {
        assertEquals(0f, bassEnergy(FloatArray(0)))
        // Верхние полосы в пульс не входят.
        assertEquals(0.5f, bassEnergy(FloatArray(64) { if (it < 16) 0.5f else 1f }), 0.001f)
        assertEquals(1f, bassEnergy(FloatArray(4) { 1f }), 0.001f)
    }

    @Test
    fun narrowScreenShowsPartOfTheWave() {
        assertEquals(1f, waveSpan(1200f, 800f))
        assertEquals(0.55f, waveSpan(300f, 800f))
        assertEquals(1f, waveSpan(300f, 0f))
    }
}
