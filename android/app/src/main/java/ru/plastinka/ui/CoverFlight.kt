package ru.plastinka.ui

import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Полноэкранный плеер открывается как на десктопе: лист выезжает снизу, обложка летит на своё место
// из мини-плеера (или с экрана волны), подписи и кнопки проступают, когда она почти на месте.
// Закрытие — тот же путь обратно, под пальцем или по кнопке.

/** Открытие и закрытие плеера, мс (`FULLSCREEN` на десктопе). */
private const val FLIGHT_MS = 320

/** Доля открытия, с которой проступают подписи и кнопки. */
private const val BLOCKS_FROM = 0.45f

/**
 * Обложка, из которой вылетает плеер: место в координатах корня, скругление и нынешний масштаб
 * (обложка волны на паузе стоит уменьшенной, полёт начинается с того размера, что на экране).
 */
@Stable
internal class CoverSpot(private val rect: Rect, val radius: Dp, private val scale: () -> Float) {
    fun shown(): Rect = scaledRect(rect, scale())
}

/** [rect], сжатый к своему центру. */
internal fun scaledRect(rect: Rect, scale: Float): Rect {
    val dx = rect.width * (1f - scale) / 2f
    val dy = rect.height * (1f - scale) / 2f
    return Rect(rect.left + dx, rect.top + dy, rect.right - dx, rect.bottom - dy)
}

/** Чья обложка сейчас на виду. */
internal enum class FlightFrom { Mini, Wave }

/** Сдвиг и масштаб обложки, стоящей на своём месте в плеере. */
internal data class FlightFrame(val x: Float, val y: Float, val scale: Float)

/** Кадр полёта из [from] в [to] при доле открытия [open]. */
internal fun flightFrame(from: Rect, to: Rect, open: Float): FlightFrame {
    if (to.width <= 0f) return FlightFrame(0f, 0f, 1f)
    val share = open.coerceIn(0f, 1f)
    return FlightFrame(
        x = lerp(from.left, to.left, share) - to.left,
        y = lerp(from.top, to.top, share) - to.top,
        scale = lerp(from.width, to.width, share) / to.width,
    )
}

/** Доля открытия после движения пальца на [delta] вниз; весь путь листа — [distance]. */
internal fun openAfterPull(open: Float, delta: Float, distance: Float): Float =
    if (distance > 0f) (open - delta / distance).coerceIn(0f, 1f) else open

/** Видимость подписей и кнопок: проступают во второй половине полёта. */
internal fun blocksShare(open: Float): Float = ((open - BLOCKS_FROM) / (1f - BLOCKS_FROM)).coerceIn(0f, 1f)

/** Полёт обложки для тех, кто показывает источник: мини-плеер и экран волны. */
internal val LocalCoverFlight = staticCompositionLocalOf<CoverFlight?> { null }

/** Открытие плеера: доля, место обложки в нём и обложка, из которой она вылетает. */
@Stable
internal class CoverFlight(private val scope: CoroutineScope) {
    /** 0 — закрыт, 1 — открыт. Меняется каждый кадр: читать в `graphicsLayer`, не в композиции. */
    var open by mutableFloatStateOf(0f)
        private set

    /** Плеер хоть немного открыт (для композиции: меняется дважды за открытие). */
    val visible by derivedStateOf { open > 0f }

    /** Откуда вылетать; задаёт `MainScreen`. */
    var from by mutableStateOf(FlightFrom.Mini)

    internal var mini by mutableStateOf<CoverSpot?>(null)
    internal var wave by mutableStateOf<CoverSpot?>(null)
    internal var place by mutableStateOf<Rect?>(null)

    /** Высота листа, px: на столько он опущен, пока плеер закрыт. */
    internal var height by mutableFloatStateOf(0f)

    internal val source: CoverSpot? get() = if (from == FlightFrom.Wave) wave else mini

    private var job: Job? = null

    /** Куда плеер идёт по последней команде: открыт или закрыт. */
    var wanted = false
        private set

    /** Открыть или закрыть до конца с того места, где плеер сейчас. */
    fun settle(shown: Boolean) {
        wanted = shown
        job?.cancel()
        val target = if (shown) 1f else 0f
        if (open == target) return
        job = scope.launch {
            animate(open, target, animationSpec = tween(FLIGHT_MS, easing = EaseOutCubic)) { value, _ -> open = value }
        }
    }

    /** Лист идёт ровно за пальцем. Уже закрывающийся плеер палец не перехватывает: иначе он открылся бы снова. */
    fun pull(delta: Float) {
        if (!wanted) return
        job?.cancel()
        job = null
        open = openAfterPull(open, delta, height)
    }

    /** Отпустили: закрывать ли (пороги те же, что у других закрываемых свайпом экранов). */
    fun pulledEnough(velocity: Float, flingPx: Float): Boolean =
        shouldDismissDown((1f - open) * height, velocity, height, flingPx)
}

@Composable
internal fun rememberCoverFlight(): CoverFlight {
    val scope = rememberCoroutineScope()
    return remember(scope) { CoverFlight(scope) }
}

/**
 * Обложка, из которой вылетает плеер: сообщает своё место и исчезает, пока летит копия. Ставится на
 * коробку без сдвигов и масштаба, иначе место посчитается вместе с ними; свой масштаб обложка
 * отдаёт через [scale]. Без [flight] (вне главного экрана) ничего не делает.
 */
@Composable
internal fun Modifier.flightSource(
    flight: CoverFlight?,
    from: FlightFrom,
    radius: Dp,
    scale: () -> Float = { 1f },
): Modifier {
    if (flight == null) return this
    DisposableEffect(flight, from) {
        onDispose { if (from == FlightFrom.Wave) flight.wave = null else flight.mini = null }
    }
    return this
        .onGloballyPositioned {
            val spot = CoverSpot(Rect(it.positionInRoot(), it.size.toSize()), radius, scale)
            if (from == FlightFrom.Wave) flight.wave = spot else flight.mini = spot
        }
        .graphicsLayer { alpha = if (flight.open > 0f && flight.from == from) 0f else 1f }
}

/** Место обложки в плеере; как и у источника — на коробке без сдвигов. */
internal fun Modifier.flightPlace(flight: CoverFlight): Modifier =
    onGloballyPositioned { flight.place = Rect(it.positionInRoot(), it.size.toSize()) }

/**
 * Сама обложка плеера. Стоит на своём месте, а пока плеер открывается, сдвинута и сжата к источнику;
 * скругление считается с поправкой на масштаб. Источника на экране нет — проявляется на месте.
 */
internal fun Modifier.flightCover(flight: CoverFlight, radius: Dp): Modifier = graphicsLayer {
    val open = flight.open
    val spot = flight.source
    val place = flight.place
    var corner = radius.toPx()
    if (open < 1f) {
        val start = spot?.shown()
        if (start != null && place != null && start.width > 0f && place.width > 0f) {
            val frame = flightFrame(start, place, open)
            transformOrigin = TransformOrigin(0f, 0f)
            translationX = frame.x
            translationY = frame.y
            scaleX = frame.scale
            scaleY = frame.scale
            corner = lerp(spot.radius.toPx(), corner, open) / frame.scale
        } else {
            val scale = 0.92f + 0.08f * open
            scaleX = scale
            scaleY = scale
            alpha = open
        }
    }
    shape = RoundedCornerShape(corner)
    clip = true
    shadowElevation = 32.dp.toPx() * open
    ambientShadowColor = Color.Transparent
    spotShadowColor = Color.Black.copy(alpha = 0.5f)
}

/** Фон плеера — лист снизу. На ходу у него скруглены верхние углы, как у острова. */
internal fun Modifier.flightSheet(flight: CoverFlight): Modifier = this
    .onSizeChanged { flight.height = it.height.toFloat() }
    .graphicsLayer {
        val away = 1f - flight.open
        translationY = away * size.height
        if (away > 0f) {
            val corner = Radius.island.toPx() * (away * 8f).coerceAtMost(1f)
            shape = RoundedCornerShape(topStart = corner, topEnd = corner)
            clip = true
        }
    }

/** Подписи и кнопки: едут вместе с листом и проступают последними. [fade] — своя прозрачность блока. */
internal fun Modifier.flightBlock(flight: CoverFlight, fade: () -> Float = { 1f }): Modifier = graphicsLayer {
    alpha = blocksShare(flight.open) * fade()
    translationY = (1f - flight.open) * flight.height
}

/** Плеер тянут вниз: он закрывается под пальцем; отпустили рано — открывается обратно. */
@Composable
internal fun Modifier.flightPull(flight: CoverFlight, onDismiss: () -> Unit): Modifier {
    val fling = with(LocalDensity.current) { SWIPE_FLING_VELOCITY.toPx() }
    val dragState = rememberDraggableState { delta -> flight.pull(delta) }
    return draggable(
        state = dragState,
        orientation = Orientation.Vertical,
        onDragStopped = { velocity ->
            if (!flight.wanted) return@draggable
            if (flight.pulledEnough(velocity, fling)) onDismiss() else flight.settle(true)
        },
    )
}
