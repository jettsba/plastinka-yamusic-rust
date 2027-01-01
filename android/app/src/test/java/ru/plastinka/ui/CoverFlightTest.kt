package ru.plastinka.ui

import androidx.compose.ui.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals

/** Полёт обложки в полноэкранный плеер и обратно. */
class CoverFlightTest {

    private val mini = Rect(16f, 700f, 64f, 748f)
    private val place = Rect(24f, 120f, 336f, 432f)

    @Test
    fun closedCoverLiesExactlyOnTheSource() {
        val frame = flightFrame(mini, place, 0f)
        // Слой сжимается от левого верхнего угла: его край встаёт на край источника.
        assertEquals(mini.left, place.left + frame.x, 0.01f)
        assertEquals(mini.top, place.top + frame.y, 0.01f)
        assertEquals(mini.width, place.width * frame.scale, 0.01f)
    }

    @Test
    fun openCoverStaysInPlace() {
        assertEquals(FlightFrame(0f, 0f, 1f), flightFrame(mini, place, 1f))
        // Доля вне 0…1 не уводит обложку дальше места.
        assertEquals(FlightFrame(0f, 0f, 1f), flightFrame(mini, place, 1.4f))
        // Место ещё не измерено: ничего не сдвигаем и не делим на ноль.
        assertEquals(FlightFrame(0f, 0f, 1f), flightFrame(mini, Rect.Zero, 0.5f))
    }

    @Test
    fun pullFollowsTheFinger() {
        assertEquals(0.5f, openAfterPull(1f, delta = 100f, distance = 200f), 0.001f)
        // Палец пошёл обратно — плеер открывается, но не больше единицы.
        assertEquals(0.75f, openAfterPull(0.5f, delta = -50f, distance = 200f), 0.001f)
        assertEquals(1f, openAfterPull(0.9f, delta = -500f, distance = 200f), 0.001f)
        assertEquals(0f, openAfterPull(0.1f, delta = 500f, distance = 200f), 0.001f)
        assertEquals(0.3f, openAfterPull(0.3f, delta = 10f, distance = 0f), 0.001f)
    }

    @Test
    fun blocksAppearInTheSecondHalf() {
        assertEquals(0f, blocksShare(0f))
        assertEquals(0f, blocksShare(0.45f))
        assertEquals(0.5f, blocksShare(0.725f), 0.001f)
        assertEquals(1f, blocksShare(1f))
    }

    @Test
    fun playerLayoutFollowsHeightAndFont() {
        assertEquals(PlayerLayout.Full, playerLayout(780f, 1f))
        // 360×640 с тремя кнопками навигации.
        assertEquals(PlayerLayout.Compact, playerLayout(568f, 1f))
        // Альбомная ориентация: без прокрутки не помещается даже с самой маленькой обложкой.
        assertEquals(PlayerLayout.Scroll, playerLayout(360f, 1f))
        // Крупный шрифт поднимает пороги, мелкий их не опускает.
        assertEquals(PlayerLayout.Scroll, playerLayout(568f, 1.5f))
        assertEquals(PlayerLayout.Scroll, playerLayout(500f, 0.85f))
    }

    @Test
    fun pausedCoverFliesFromItsShownSize() {
        // Обложка волны на паузе сжата к центру: края сдвигаются внутрь поровну.
        val shown = scaledRect(Rect(0f, 10f, 100f, 110f), 0.8f)
        assertEquals(10f, shown.left, 0.01f)
        assertEquals(20f, shown.top, 0.01f)
        assertEquals(90f, shown.right, 0.01f)
        assertEquals(100f, shown.bottom, 0.01f)
        assertEquals(mini, scaledRect(mini, 1f))
    }
}
