package ru.plastinka.ui

import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp

// Дорожка: тонкая линия, которая показывает, где сейчас музыка (десктоп: src/ui/rail.rs).

/** Сыгранная доля: длительность приходит от сервера и бывает нулевой. */
fun cleanShare(share: Float): Float = if (share.isFinite()) share.coerceIn(0f, 1f) else 0f

/** Левый край подписи времени: по центру над [point], но не дальше краёв дорожки. */
fun bubbleLeft(point: Float, width: Float, railWidth: Float): Float {
    val left = point - width / 2f
    val max = (railWidth - width).coerceAtLeast(0f)
    return if (left.isFinite()) left.coerceIn(0f, max) else 0f
}

/** Полоса со скруглёнными концами по центру высоты [middle]. */
private fun DrawScope.pill(color: Color, width: Float, middle: Float, thickness: Float) {
    if (width <= 0f || thickness <= 0f) return
    drawRoundRect(
        color,
        topLeft = Offset(0f, middle - thickness / 2f),
        size = Size(width, thickness),
        cornerRadius = CornerRadius(thickness / 2f),
    )
}

/** Линия 2 dp под играющей строкой. [fraction] читается в фазе рисования. */
@Composable
fun ThinRail(fraction: () -> Float, modifier: Modifier = Modifier) {
    val track = Pl.tint(0.14f)
    val fill = Pl.accent
    Canvas(modifier.fillMaxWidth().height(2.dp)) {
        pill(track, size.width, size.height / 2f, size.height)
        pill(fill, size.width * cleanShare(fraction()), size.height / 2f, size.height)
    }
}

/**
 * Дорожка перемотки: зона 40 dp, линия 4 dp, а пока её тянут — 12 dp и над точкой подпись
 * [label]. Нажатие — перейти, перетаскивание — один [onSeek] при отпускании, отмена — без
 * перемотки. [onGrab] отдаёт долю под пальцем, `null` — отпустили. [fraction] читается в фазе
 * рисования. Без [enabled] — пустая линия без жестов.
 */
@Composable
fun SeekRail(
    fraction: () -> Float,
    enabled: Boolean,
    onSeek: (Float) -> Unit,
    label: (Float) -> String,
    modifier: Modifier = Modifier,
    trackColor: Color = Pl.tint(0.14f),
    onGrab: (Float?) -> Unit = {},
) {
    // Жесты живут дольше одной композиции: берём свежие обработчики.
    val seek by rememberUpdatedState(onSeek)
    val grab by rememberUpdatedState(onGrab)
    var drag by remember { mutableStateOf<Float?>(null) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val grabbed = animateFloatAsState(
        if (drag != null) 1f else 0f,
        tween(160, easing = EaseOutCubic),
        label = "rail-grab",
    )
    // Дорожку могли убрать или выключить посреди перетаскивания: отмены жеста тогда не будет.
    DisposableEffect(enabled) {
        onDispose {
            if (drag != null) {
                drag = null
                grab(null)
            }
        }
    }
    val fill = Pl.accent
    val bubble = Pl.text
    val letters = Pl.surface1
    val style = PlType.captionStrong
    val measurer = rememberTextMeasurer()
    val gestures = if (!enabled) {
        Modifier
    } else {
        Modifier
            .pointerInput(Unit) {
                detectTapGestures { offset -> seek(cleanShare(offset.x / widthPx)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val f = cleanShare(offset.x / widthPx)
                        drag = f
                        grab(f)
                    },
                    onDragEnd = {
                        drag?.let(seek)
                        drag = null
                        grab(null)
                    },
                    onDragCancel = {
                        drag = null
                        grab(null)
                    },
                ) { change, amount ->
                    change.consume()
                    val next = cleanShare((drag ?: fraction()) + amount / widthPx)
                    drag = next
                    grab(next)
                }
            }
    }
    Canvas(modifier.fillMaxWidth().height(40.dp).then(gestures)) {
        widthPx = size.width.coerceAtLeast(1f)
        val shown = grabbed.value
        val thickness = (4f + 8f * shown).dp.toPx()
        val middle = size.height / 2f
        val share = cleanShare(drag ?: fraction())
        pill(trackColor, size.width, middle, thickness)
        if (!enabled) return@Canvas
        pill(fill, size.width * share, middle, thickness)
        if (shown > 0f) {
            val text = measurer.measure(label(share), style, maxLines = 1)
            val width = text.size.width + 16.dp.toPx()
            val height = 24.dp.toPx()
            val left = bubbleLeft(size.width * share, width, size.width)
            // Над линией с зазором 6 dp; проявляется с подъёмом на 4 dp.
            val top = middle - thickness / 2f - 6.dp.toPx() - height + 4.dp.toPx() * (1f - shown)
            drawRoundRect(
                bubble,
                topLeft = Offset(left, top),
                size = Size(width, height),
                cornerRadius = CornerRadius(7.dp.toPx()),
                alpha = shown,
            )
            drawText(
                text,
                color = letters,
                topLeft = Offset(left + 8.dp.toPx(), top + (height - text.size.height) / 2f),
                alpha = shown,
            )
        }
    }
}

/** Прозрачность остального экрана, пока тянут дорожку: 1 → 0,25 за 160 мс. */
@Composable
fun rememberGrabFade(grabbed: Boolean): State<Float> = animateFloatAsState(
    if (grabbed) 0.25f else 1f,
    tween(160, easing = EaseOutCubic),
    label = "grab-fade",
)
