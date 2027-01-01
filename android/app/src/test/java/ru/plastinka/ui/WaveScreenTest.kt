package ru.plastinka.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.plastinka.data.HistoryContext
import ru.plastinka.data.Track
import ru.plastinka.playback.QueueHolder
import ru.plastinka.playback.togetherQueueTitle

class WaveScreenTest {
    private fun track(id: String) = Track(id, "Песня $id", emptyList(), null, null, null, true, null)

    private val idle = QueueHolder.WaveLoad()

    @Test
    fun waitingShowsLoadingWaveEvenWithoutNext() {
        val next = waveNextLabel(null, QueueHolder.WaveLoad(waiting = true))
        assertEquals("Загружаем волну…", next.text)
        assertTrue(next.loading)
    }

    @Test
    fun nextTrackIsShownWhenKnown() {
        val next = waveNextLabel(track("b"), idle)
        assertTrue(next.text.startsWith("Далее: Песня b"))
        assertFalse(next.loading)
    }

    @Test
    fun blockedWithoutNextIsUnknown() {
        assertEquals("Далее: пока неизвестно", waveNextLabel(null, QueueHolder.WaveLoad(blocked = true)).text)
    }

    @Test
    fun noNextWhileLoadingSaysLoading() {
        val next = waveNextLabel(null, idle)
        assertEquals("Далее: загружаем…", next.text)
        assertFalse(next.loading)
    }

    @Test
    fun blockedDoesNotHideKnownNext() {
        assertTrue(waveNextLabel(track("b"), QueueHolder.WaveLoad(blocked = true)).text.startsWith("Далее: Песня b"))
    }

    @Test
    fun previousIsOffOnFirstWaveTrackOnly() {
        assertFalse(canGoPrevious(foreign = false, current = 0))
        assertTrue(canGoPrevious(foreign = false, current = 1))
        assertTrue(canGoPrevious(foreign = true, current = 0))
    }

    @Test
    fun togetherTitleNamesThePeer() {
        assertEquals("Слушаю с Аня", togetherQueueTitle("Аня"))
        assertEquals("Слушаю вместе", togetherQueueTitle(null))
        assertEquals("Слушаю вместе", togetherQueueTitle("  "))
    }

    @Test
    fun slaveQueueShowsTogetherTitleAsSource() {
        val title = togetherQueueTitle("Аня")
        val queue = QueueHolder.State(listOf(track("a")), 0, title, false, HistoryContext.Other(title))
        assertEquals("Слушаю с Аня", queueSourceLabel(queue))
    }

    @Test
    fun waveLoadFlagsFollowHolder() {
        QueueHolder.setWaveWaiting(true)
        assertEquals(QueueHolder.WaveLoad(waiting = true), QueueHolder.waveLoad.value)
        QueueHolder.setWaveBlocked()
        assertEquals(QueueHolder.WaveLoad(blocked = true), QueueHolder.waveLoad.value)
        // Новое ожидание снимает «ничего не нашлось».
        QueueHolder.setWaveWaiting(true)
        assertEquals(QueueHolder.WaveLoad(waiting = true), QueueHolder.waveLoad.value)
        QueueHolder.setWaveWaiting(false)
        assertEquals(QueueHolder.WaveLoad(), QueueHolder.waveLoad.value)
    }

    // Числа как в тестах десктопа: таблетка — 8,6 на знак плюс поля, зазор 6.
    private fun pill(chars: Int): Float = chars * 8.6f + 16f

    @Test
    fun pillsFillEvenRows() {
        val wide = 648f
        assertEquals(listOf(6), choiceRows(6, pill(10), wide, 6f))
        assertEquals(listOf(4), choiceRows(4, pill(12), wide, 6f))
        // Узкое окно: строки почти равные.
        assertEquals(listOf(3, 3), choiceRows(6, pill(10), 428f, 6f))
        assertEquals(listOf(3, 2), choiceRows(5, pill(9), 428f, 6f))
        assertEquals(listOf(2, 2), choiceRows(4, pill(12), 428f, 6f))
        // Совсем тесно — по одной; пустая группа не падает.
        assertEquals(listOf(1, 1, 1), choiceRows(3, pill(12), 60f, 6f))
        assertEquals(listOf(0), choiceRows(0, pill(0), 60f, 6f))
    }

    @Test
    fun coverTakesWhatIsLeft() {
        // Узко — по ширине, низко — по высоте; пределы 120 и 320.
        assertEquals(288f, waveCoverSide(width = 344f, height = 900f, rest = 378f))
        assertEquals(174f, waveCoverSide(width = 344f, height = 552f, rest = 378f))
        assertEquals(120f, waveCoverSide(width = 344f, height = 400f, rest = 378f))
        assertEquals(320f, waveCoverSide(width = 600f, height = 900f, rest = 378f))
    }
}
