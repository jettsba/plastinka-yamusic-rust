package ru.plastinka.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import ru.plastinka.playback.SpectrumHub

/** Наименьший шаг столбиков: уже полосы слились бы в сплошную заливку. */
private val MIN_PITCH = 6.dp

/** Доля альфы столбика у верха зоны. */
private const val TOP_ALPHA = 0.12f

/**
 * Полосы спектра, сведённые к [count] столбикам: соседние объединяются по максимуму, чтобы
 * отдельный пик не терялся. Больше исходного числа полос не делается.
 */
internal fun barLevels(levels: FloatArray, count: Int): FloatArray {
    val size = levels.size
    val bars = count.coerceIn(0, size)
    return FloatArray(bars) { i ->
        var peak = 0f
        for (j in i * size / bars until (i + 1) * size / bars) {
            peak = maxOf(peak, levels.getOrElse(j) { 0f })
        }
        peak
    }
}

/**
 * Столбики спектра играющего звука: расходятся от точки [center] (доля ширины) в обе стороны,
 * басы у неё, верха к краям; как на десктопе. Пока экран на виду (STARTED), держим
 * подписку на [SpectrumHub]: без зрителей анализ не работает. Значения читаются в фазе
 * рисования, поэтому на кадре перерисовывается только Canvas, а не весь плеер.
 */
@Composable
fun SpectrumBars(
    color: Color,
    modifier: Modifier = Modifier,
    center: Float = 0.5f,
    /** Пока звука нет, рисовать неподвижный образец (предпросмотр в настройках). */
    idleDemo: Boolean = false,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            SpectrumHub.acquire()
            try {
                awaitCancellation()
            } finally {
                SpectrumHub.release()
            }
        }
    }
    val path = remember { Path() }
    Canvas(modifier) {
        // Чтение состояния внутри рисования: меняется только эта фаза.
        SpectrumHub.tick.longValue
        val live = SpectrumHub.levels
        if (live.isEmpty() || size.width <= 0f) return@Canvas
        // Визуализатор выключен в настройках.
        if (!SpectrumHub.enabled) return@Canvas
        val levels = if (idleDemo && live.all { it <= 0.001f }) demoLevels(live.size) else live
        val middle = size.width * center.coerceIn(0f, 1f)
        // Дальняя от центра сторона вмещает все столбики, ближняя обрезает их краем.
        val far = maxOf(middle, size.width - middle)
        val bars = barLevels(levels, (far / MIN_PITCH.toPx()).toInt().coerceAtLeast(1))
        val pitch = far / bars.size
        val half = pitch / 4f
        path.rewind()
        for (i in bars.indices) {
            val h = bars.getOrElse(i) { 0f }.coerceIn(0f, 1f) * size.height
            // Тишина не рисуется вовсе.
            if (h < 0.5f) continue
            val corner = CornerRadius(minOf(half, h))
            val offset = (i + 0.5f) * pitch
            for (x in floatArrayOf(middle - offset, middle + offset)) {
                if (x + half <= 0f || x - half >= size.width) continue
                path.addRoundRect(
                    RoundRect(
                        Rect(x - half, size.height - h, x + half, size.height),
                        topLeft = corner,
                        topRight = corner,
                    ),
                )
            }
        }
        // Одна кисть на все столбики: цвет тает по высоте всей зоны, а не каждого столбика.
        drawPath(
            path,
            Brush.verticalGradient(
                listOf(color.copy(alpha = color.alpha * TOP_ALPHA), color),
                startY = 0f,
                endY = size.height,
            ),
        )
    }
}

/** Неподвижный образец столбиков: плавные холмы без случайности. */
private fun demoLevels(count: Int): FloatArray =
    FloatArray(count) { i ->
        val x = i.toFloat()
        val wave = 0.5f + 0.25f * kotlin.math.sin(x * 0.55f) + 0.2f * kotlin.math.sin(x * 1.7f + 1f)
        val tilt = 1f - 0.5f * kotlin.math.abs(x / count - 0.35f)
        (wave * tilt).coerceIn(0.08f, 0.95f)
    }
