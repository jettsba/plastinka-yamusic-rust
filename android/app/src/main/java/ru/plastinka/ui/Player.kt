package ru.plastinka.ui

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import ru.plastinka.R
import ru.plastinka.data.FckCensor
import ru.plastinka.data.Prefs
import ru.plastinka.data.Track
import ru.plastinka.playback.QualityHolder
import ru.plastinka.playback.QueueHolder
import ru.plastinka.playback.currentTrack
import ru.plastinka.playback.mergeRecent

/** Позиция и длительность в миллисекундах. `data`: равное значение (на паузе) ничего не перерисовывает. */
data class Progress(val positionMs: Long, val durationMs: Long) {
    val fraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * Доля сыгранного у текущего трека для дорожек мини-плеера и строк: опрос один на весь интерфейс.
 * Лямбду вызывать в фазе рисования.
 */
val LocalPlayed = compositionLocalOf<() -> Float> { { 0f } }

/**
 * Опрос позиции плеера; длительность трека — запасной вариант, пока плеер её не знает.
 * Идёт только пока экран хотя бы STARTED: в фоне опрашивать некому.
 */
@Composable
fun rememberProgress(player: PlayerController?, track: Track?): State<Progress> {
    val state = remember { mutableStateOf(Progress(0, 0)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(player, track?.id, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val duration = player?.durationMs?.takeIf { it > 0 } ?: track?.durationMs ?: 0L
                state.value = Progress(player?.positionMs ?: 0L, duration)
                delay(300)
            }
        }
    }
    return state
}

/**
 * Цвет VibeColorizer под играющий трек при любом источнике (волна, «Мне
 * нравится», альбом, плейлист, поиск, очередь): преобладающий цвет обложки, а у
 * чёрно-белой — цвет из ответа волны. Окраска выключена в настройках — акцент темы.
 * Красит фон «Моей волны» и спектр под плеером; кнопки, дорожка, сердце и выбранные
 * значки всегда цвета акцента ([Pl.accent]), как на десктопе. Смена цвета плавная, 300 мс.
 */
@Composable
fun rememberTint(queue: QueueHolder.State, track: Track?): Color {
    val accent = Pl.accent
    val enabled = Prefs.vibeColorizer && track != null
    // Цвет из ответа волны есть только у треков самой волны.
    val own = if (enabled && queue.isWave) track?.vibe else null
    val coverUrl = track?.coverUrl("600x600")?.takeIf { enabled }
    val cover by rememberCoverDominant(coverUrl)
    val target = if (enabled) Vibe.pick(own, cover, accent) else accent
    val tint by animateColorAsState(target, tween(300), label = "tint")
    return tint
}

/** Время `м:сс` слева и справа от перемотки. Пока тянут ([grabbed]), слева — ярче: это время точки. */
@Composable
fun TimeRow(position: Long, duration: Long, color: Color, modifier: Modifier = Modifier, grabbed: Boolean = false) {
    val style = PlType.caption.copy(fontFeatureSettings = "tnum")
    val point = if (grabbed) PlType.captionStrong.copy(fontFeatureSettings = "tnum") else style
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        PlText(formatDuration(position), point, if (grabbed) Pl.text else color)
        PlText(formatDuration(duration), style, color)
    }
}

// ------------------------------------------------------------- мини-плеер

@Composable
fun MiniPlayer(
    track: Track,
    player: PlayerController?,
    liked: Boolean,
    onLike: () -> Unit,
    onOpen: () -> Unit,
) {
    // Свайп влево/вправо — следующий/предыдущий трек (те же вызовы, что у кнопок плеера).
    val swipe = rememberSwipeOffset()
    val playing = player?.playWhenReady?.collectAsStateWithLifecycle()?.value ?: false
    val buffering = player?.buffering?.collectAsStateWithLifecycle()?.value ?: false
    val queue by QueueHolder.state.collectAsStateWithLifecycle()
    // VibeColorizer красит только спектр; дорожка, сердце и кнопка — акцент.
    val tint = rememberTint(queue, track)
    Box(Modifier.fillMaxWidth().padding(start = ISLAND_GAP, end = ISLAND_GAP, top = ISLAND_GAP)) {
        Box(
            Modifier
                .trackSwipe(swipe, player != null, player != null, { player?.previous() }, { player?.next() })
                // Свайп вверх открывает полноэкранный плеер.
                .swipeUpToOpen(onOpen)
                .fillMaxWidth()
                .height(64.dp)
                .island(Pl.surface1)
                .clickable(onClick = onOpen),
        ) {
            // Приглушённые столбики за содержимым.
            SpectrumBars(
                tint.copy(alpha = 0.18f),
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(34.dp),
                center = 0.86f,
            )
            Row(
                Modifier.fillMaxSize().padding(start = 8.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Отсюда вылетает обложка полноэкранного плеера.
                Box(Modifier.flightSource(LocalCoverFlight.current, FlightFrom.Mini, Radius.tile)) {
                    Cover(track.coverUrl("100x100"), track.id, 48.dp, Radius.tile, fadeMs = COVER_FADE_MS)
                }
                Spacer(Modifier.width(12.dp))
                // Тексты подняты на 2 dp, чтобы дорожка под ними их не касалась.
                Column(Modifier.weight(1f).offset(y = (-2).dp)) {
                    // Не помещается — бегущая строка (пауза 2 с, 40 dp/с), как в мини-окне десктопа.
                    // Название и исполнитель здесь не ссылки: нажатие по карточке открывает плеер.
                    MarqueeText(track.displayTitle, PlType.bodyMedium, Pl.text)
                    MarqueeText(track.artistNames, PlType.secondary, Pl.text2)
                }
                // Зона нажатия сердца 40 dp: по 3 dp слева и справа дают зазор 12 dp до значка.
                Spacer(Modifier.width(3.dp))
                HeartButton(liked, onLike, 22.dp)
                Spacer(Modifier.width(3.dp))
                PlayButton(40.dp, playing, onClick = { player?.toggle() }, loading = buffering)
            }
            // Дорожка начинается там же, где название: поле 8, обложка 48, зазор 12.
            ThinRail(
                LocalPlayed.current,
                Modifier.align(Alignment.BottomStart).padding(start = 68.dp, end = 12.dp, bottom = 5.dp),
            )
        }
    }
}

// ---------------------------------------------------- полноэкранный плеер

/** Высота места под визуализатор спектра внизу плеера. */
private val VISUALIZER_HEIGHT = 66.dp

/** Доля высоты экрана снизу, на которой фон темнеет к низу. */
private const val BACKDROP_BOTTOM_FRACTION = 0.54f

/**
 * Фон полноэкранного плеера и экрана текста: размытая обложка на весь экран,
 * затемнение `scrim` (0,45 у плеера, 0,6 у текста) и градиент
 * «прозрачный → чёрный 80 %» по нижней части. Настройка «Размытая обложка»
 * выключена — вместо картинки ровный фон темы с лёгким градиентом.
 */
@Composable
internal fun CoverBackdrop(track: Track, scrim: Float) {
    Box(Modifier.fillMaxSize()) {
        if (!Prefs.blurCover) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Pl.surface2, Pl.bg))))
        } else {
            val blurred = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            Box(Modifier.fillMaxSize().background(coverPlaceholder(track.id)))
            AsyncImage(
                model = track.coverUrl("600x600")?.let { fadingCover(it, COVER_FADE_MS) },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(if (blurred) Modifier.blur(48.dp) else Modifier),
            )
            // Затемнение плотнее там, где размытия нет.
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (blurred) scrim else scrim + 0.3f)))
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(BACKDROP_BOTTOM_FRACTION)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))),
        )
    }
}

/** Высота [SeekSection]. */
internal val SEEK_HEIGHT = 48.dp

/**
 * Перемотка и время под ней. Зона дорожки 40 dp, время заходит на её нижний край:
 * жестов у него нет, а линия остаётся выше. [onGrab] отдаёт долю под пальцем. [progress] —
 * лямбда: позиция читается здесь, и экран вокруг не перекомпоновывается на каждом её шаге.
 */
@Composable
internal fun SeekSection(
    progress: () -> Progress,
    player: PlayerController?,
    modifier: Modifier = Modifier,
    onGrab: (Float?) -> Unit = {},
) {
    var preview by remember { mutableStateOf<Float?>(null) }
    val now = progress()
    val duration = now.durationMs
    Box(modifier.fillMaxWidth().height(SEEK_HEIGHT)) {
        SeekRail(
            fraction = { progress().fraction },
            enabled = duration > 0,
            onSeek = { f -> player?.seekTo((f * duration).toLong()) },
            label = { f -> formatDuration((f * duration).toLong()) },
            trackColor = Pl.tint(0.22f),
            onGrab = {
                preview = it
                onGrab(it)
            },
        )
        TimeRow(
            preview?.let { (it * duration).toLong() } ?: now.positionMs,
            duration,
            Pl.tint(0.7f),
            Modifier.align(Alignment.BottomStart),
            grabbed = preview != null,
        )
    }
}

/**
 * Управление: перемешать, назад, пуск/пауза, вперёд, повтор. Значки стоят с равными
 * промежутками и полями 28, но зоны нажатия не меньше 44 dp, поэтому промежутки между
 * зонами пересчитаны. VibeColorizer кнопки не красит: они всегда цвета акцента. В «Моей
 * волне» перемешивание выключено, а повтор переключается «выкл ↔ трек».
 */
@Composable
internal fun PlayerControls(
    queue: QueueHolder.State,
    player: PlayerController?,
    playSize: Dp,
    skipSize: Dp,
) {
    val playing = player?.playWhenReady?.collectAsStateWithLifecycle()?.value ?: false
    val buffering = player?.buffering?.collectAsStateWithLifecycle()?.value ?: false
    val shuffle = player?.shuffle?.collectAsStateWithLifecycle()?.value ?: false
    val repeat = player?.repeatMode?.collectAsStateWithLifecycle()?.value ?: Player.REPEAT_MODE_OFF
    // В волне перемешивания нет, а повтор переключается «выкл ↔ трек».
    val sync by ru.plastinka.sync.SyncPlayBridge.ui.collectAsStateWithLifecycle()
    val shuffleOff = queue.isWave || (sync.role == ru.plastinka.sync.PlayRole.Slave && sync.wave)
    val context = LocalContext.current
    val edge = 22.dp
    val touch = 44.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Промежуток между значками: пять значков, поля 28 по бокам.
        val gap = (maxWidth - 56.dp - edge * 2 - skipSize * 2 - playSize) / 4
        // Между зонами нажатия: крайняя зона шире значка на 11 dp с каждой стороны.
        val outer = (gap + skipSize / 2 - 33.dp).coerceAtLeast(0.dp)
        val inner = (gap + skipSize / 2 - 22.dp).coerceAtLeast(0.dp)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 28.dp - (touch - edge) / 2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlIcon(
                R.drawable.ic_shuffle,
                edge,
                when {
                    shuffleOff -> Pl.textDisabled
                    shuffle -> Pl.accent
                    else -> Pl.text2
                },
                // В волне значок приглушён, но нажимается: нажатие только объясняет, почему так.
                onClick = {
                    if (shuffleOff) {
                        Toast.makeText(context.applicationContext, WAVE_NO_SHUFFLE_HINT, Toast.LENGTH_SHORT).show()
                    } else {
                        player?.toggleShuffle()
                    }
                },
            )
            Spacer(Modifier.width(outer))
            ControlIcon(R.drawable.ic_previous_filled, skipSize, Pl.text, onClick = { player?.previous() })
            Spacer(Modifier.width(inner))
            PlayButton(
                playSize,
                playing,
                onClick = { player?.toggle() },
                loading = buffering,
                color = Pl.accentFill,
                onColor = Pl.onAccent,
            )
            Spacer(Modifier.width(inner))
            ControlIcon(R.drawable.ic_next_filled, skipSize, Pl.text, onClick = { player?.next() })
            Spacer(Modifier.width(outer))
            ControlIcon(
                if (repeat == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                edge,
                if (repeat != Player.REPEAT_MODE_OFF) Pl.accent else Pl.text2,
                onClick = { if (queue.isWave) player?.toggleWaveRepeat() else player?.cycleRepeat() },
            )
        }
    }
}

/** Кнопка нижнего ряда плеера: значок и подпись; без [showLabel] — квадратная 44 dp. */
@Composable
private fun GlassButton(
    label: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    showLabel: Boolean = false,
    tint: Color = Pl.text,
) {
    val shape = RoundedCornerShape(11.dp)
    Row(
        Modifier
            .height(44.dp)
            .then(if (showLabel) Modifier else Modifier.width(44.dp))
            .clip(shape)
            .background(Color.White.copy(alpha = 0.12f), shape)
            .then(if (showLabel) Modifier else Modifier.semantics { contentDescription = label })
            .clickable(onClick = onClick)
            .padding(horizontal = if (showLabel) 14.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlIcon(icon, 18.dp, tint)
        if (showLabel) PlText(label, PlType.secondaryStrong, Pl.text, maxLines = 1)
    }
}

/**
 * Нижний ряд: «Текст», «Очередь», «Мини-плеер» и «Устройства». Подписи у первых двух
 * прячутся, когда ряд с ними не помещается по ширине (узкий экран, крупный шрифт).
 */
@Composable
private fun PlayerBottomRow(
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
    onMiniPlayer: (() -> Unit)?,
    onDevices: () -> Unit,
    devicesTint: Color,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val style = PlType.secondaryStrong
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val labels = with(density) {
            (measurer.measure("Текст", style).size.width + measurer.measure("Очередь", style).size.width).toDp()
        }
        // Кнопка с подписью: поля 14, значок 18 и зазор 8; квадратные по 44; между кнопками 10.
        val squares = if (onMiniPlayer != null) 2 else 1
        val needed = labels + (14.dp * 2 + 18.dp + 8.dp) * 2 + 44.dp * squares + 10.dp * (squares + 1)
        val showLabels = needed + 16.dp * 2 <= maxWidth
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            GlassButton("Текст", R.drawable.ic_lyrics, onLyrics, showLabels)
            GlassButton("Очередь", R.drawable.ic_queue, onQueue, showLabels)
            if (onMiniPlayer != null) GlassButton("Мини-плеер", R.drawable.ic_pip, onMiniPlayer)
            // «Устройства»: слушать вместе.
            GlassButton("Слушать вместе", R.drawable.ic_devices, onDevices, tint = devicesTint)
        }
    }
}

/** Значок качества потока, например «MP3 · 320»; нажатие открывает «Настройки звука». */
@Composable
internal fun QualityBadge(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .height(22.dp)
            .clip(shape)
            .background(Pl.tint(0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        PlText(label, PlType.micro.copy(fontFeatureSettings = "tnum"), Pl.text, maxLines = 1)
    }
}

/**
 * Однострочный текст, который не помещается по ширине, уезжает бегущей строкой
 * (как в десктопном плеере: пауза 2 с, 40 dp/с), а не обрезается.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MarqueeText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
) {
    Text(
        text = text,
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        textAlign = textAlign,
        modifier = modifier.basicMarquee(
            iterations = Int.MAX_VALUE,
            repeatDelayMillis = 2000,
            initialDelayMillis = 2000,
            velocity = 40.dp,
        ),
    )
}

/** Смена обложки при смене трека, мс (`COVER` на десктопе). */
internal const val COVER_FADE_MS = 260

/** Раскладка плеера по высоте окна. */
internal enum class PlayerLayout { Full, Compact, Scroll }

/**
 * Обычные телефоны — [PlayerLayout.Full], низкие — [PlayerLayout.Compact] с тесными отступами.
 * Если и так обложка не встанет (альбомная ориентация, разделённый экран), плеер прокручивается.
 * Крупный шрифт поднимает оба порога. [height] — высота без системных панелей, dp.
 */
internal fun playerLayout(height: Float, fontScale: Float): PlayerLayout {
    val text = 110f * (fontScale - 1f).coerceAtLeast(0f)
    return when {
        height < 520f + text -> PlayerLayout.Scroll
        height < 700f + text -> PlayerLayout.Compact
        else -> PlayerLayout.Full
    }
}

/** Наименьшая сторона обложки в плеере. */
private val COVER_MIN = 96.dp

/** Высота всего, кроме обложки, когда плеер прокручивается: остаток экрана достаётся ей. */
private val SCROLL_REST = 344.dp

@Composable
internal fun FullPlayer(
    queue: QueueHolder.State,
    player: PlayerController?,
    model: AppViewModel,
    // Полёт обложки: открытие и закрытие плеера, в том числе под пальцем.
    flight: CoverFlight,
    onClose: () -> Unit,
    // Меню трека просило открыть текст песни: плеер сразу показывает его и сообщает через [onLyricsShown].
    lyricsPending: Boolean = false,
    onLyricsShown: () -> Unit = {},
    // Выключается на время анимации закрытия: уходящий плеер не перехватывает «назад».
    backEnabled: Boolean = true,
    // Кнопка «Мини-плеер» (PiP); `null` — режим на устройстве не поддерживается.
    onMiniPlayer: (() -> Unit)? = null,
    // Раздел «Слушать вместе» в настройках (из нижней панели «Устройства»).
    onOpenSyncSettings: () -> Unit = {},
) {
    val track = queue.currentTrack() ?: return
    BackHandler(enabled = backEnabled, onBack = onClose)
    val links = rememberTrackLinks(track)

    // Свайп по обложке: влево — следующий трек, вправо — предыдущий (как кнопки управления).
    val coverSwipe = rememberSwipeOffset()
    // VibeColorizer красит здесь только спектр; кнопки, перемотка и значки — акцент.
    val tint = rememberTint(queue, track)
    val liked by QueueHolder.likedIds.collectAsStateWithLifecycle()
    val qualities by QualityHolder.state.collectAsStateWithLifecycle()
    val progress by rememberProgress(player, track)
    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showSound by remember { mutableStateOf(false) }
    var showSync by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    // Пока тянут дорожку, всё, кроме обложки и самой дорожки, бледнеет.
    var grabbed by remember { mutableStateOf(false) }
    val fade = rememberGrabFade(grabbed)
    val faded = { fade.value }
    val syncLinked = syncLinked()
    LaunchedEffect(lyricsPending) {
        if (lyricsPending) {
            showLyrics = true
            onLyricsShown()
        }
    }
    // Плеер закрывается: листы и текст не должны пережить его, если его откроют снова.
    LaunchedEffect(backEnabled) {
        if (!backEnabled) {
            showQueue = false
            showLyrics = false
            showSound = false
            showSync = false
            showShare = false
        }
    }

    BoxWithConstraints(
        Modifier
            // Свайп вниз закрывает плеер: лист идёт за пальцем, обложка летит обратно.
            .flightPull(flight, onClose)
            .fillMaxSize()
            // Плеер лежит поверх вкладок: нажатия мимо кнопок не должны
            // проваливаться в список и нижнее меню под ним.
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        val insets = WindowInsets.systemBars.asPaddingValues()
        val free = maxHeight - insets.calculateTopPadding() - insets.calculateBottomPadding()
        val layout = playerLayout(free.value, LocalDensity.current.fontScale)
        val full = layout == PlayerLayout.Full
        val scrolls = layout == PlayerLayout.Scroll

        // Лист: фон и спектр выезжают снизу.
        Box(Modifier.fillMaxSize().flightSheet(flight).background(Color.Black)) {
            CoverBackdrop(track, scrim = 0.45f)
            // Спектр внизу во всю ширину, над полосой навигации; в прокрутке ему нет места.
            if (!scrolls) {
                SpectrumBars(
                    tint.copy(alpha = 0.42f),
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .fillMaxWidth()
                        .height(VISUALIZER_HEIGHT),
                    center = 0.5f,
                )
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier),
        ) {
            // Шапка 48 dp: «вниз» слева, «Играет из» и источник по центру, справа «Поделиться» и «…».
            // Кнопка «…» есть всегда; переход к альбому или исполнителю закрывает плеер.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .flightBlock(flight, faded)
                    .padding(start = 10.dp, end = 12.dp),
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .size(44.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .semantics { contentDescription = "Свернуть" }
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    PlIcon(R.drawable.ic_chevron_down, 28.dp, Pl.text)
                }
                // «Текст» из меню трека открывается поверх этого плеера.
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalOpenCurrentLyrics provides { showLyrics = true },
                ) {
                    TrackMoreButton(
                        track,
                        Modifier.align(Alignment.CenterEnd),
                        iconSize = 24.dp,
                        tint = Pl.text,
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .offset(x = (-44).dp)
                        .size(40.dp)
                        .clip(RoundedCornerShape(Radius.control))
                        .semantics { contentDescription = "Поделиться" }
                        .clickable { showShare = true },
                    contentAlignment = Alignment.Center,
                ) {
                    PlIcon(R.drawable.ic_share, 22.dp, Pl.text)
                }
                Column(
                    Modifier.align(Alignment.Center).padding(horizontal = 100.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PlText("Играет из", PlType.caption, Color.White.copy(alpha = 0.6f), maxLines = 1)
                    PlText(queue.title, PlType.secondaryStrong, maxLines = 1)
                }
            }
            // Обложка: поля по 24; на низком экране ужимается, но не меньше 96 dp.
            val coverTop = if (full) 20.dp else if (scrolls) 8.dp else 12.dp
            val coverBottom = if (full) 24.dp else if (scrolls) 8.dp else 12.dp
            BoxWithConstraints(
                Modifier
                    .then(
                        if (scrolls) {
                            Modifier.height(maxOf(COVER_MIN, free - SCROLL_REST) + coverTop + coverBottom)
                        } else {
                            Modifier.weight(1f)
                        },
                    )
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = coverTop, bottom = coverBottom),
                contentAlignment = Alignment.Center,
            ) {
                val side = minOf(maxWidth, maxHeight).coerceAtLeast(COVER_MIN)
                Box(Modifier.size(side).flightPlace(flight)) {
                    Box(
                        Modifier.trackSwipe(
                            coverSwipe,
                            canPrevious = player != null,
                            canNext = player != null,
                            onPrevious = { player?.previous() },
                            onNext = { player?.next() },
                        ),
                    ) {
                        // Скругление и тень рисует `flightCover`: они меняются по пути.
                        Cover(
                            track.coverUrl("600x600"),
                            track.id,
                            side,
                            0.dp,
                            Modifier.flightCover(flight, Radius.bigCover),
                            fadeMs = COVER_FADE_MS,
                            preview = track.coverUrl("100x100"),
                        )
                    }
                }
            }
            Column(Modifier.fillMaxWidth().flightBlock(flight, faded).padding(horizontal = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MarqueeText(track.displayTitle, PlType.playerTitle, Pl.text, links.title)
                        MarqueeText(track.artistNames, PlType.subhead, Color.White.copy(alpha = 0.78f), links.artists)
                    }
                    Spacer(Modifier.width(4.dp))
                    // «Не нравится»: работает только в «Моей волне», вне её серая и без нажатия (как на десктопе).
                    val inWave = queue.isWave
                    Box(
                        Modifier
                            .offset(x = 5.dp)
                            .size(40.dp)
                            .clip(RoundedCornerShape(Radius.control))
                            .semantics { contentDescription = "Не нравится" }
                            .then(if (inWave) Modifier.clickable { model.dislikeWaveTrack(player) } else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        PlIcon(R.drawable.ic_dislike, 26.dp, if (inWave) Pl.text2 else Pl.textDisabled)
                    }
                    // Зона нажатия 40 dp шире значка 26: сдвиг, чтобы значок встал у поля 24.
                    HeartButton(liked.contains(track.id), { model.toggleLike(track) }, 26.dp, Modifier.offset(x = 7.dp))
                }
                Spacer(Modifier.height(if (full) 12.dp else 8.dp))
                // Место под значок держим всегда, чтобы вёрстка не прыгала, пока качество неизвестно.
                Row(
                    Modifier.height(22.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    qualities[track.id]?.label?.let { QualityBadge(it) { showSound = true } }
                    if (rememberIsAi(track)) AiTag(color = Pl.text)
                    if (FckCensor.hasReplacement(track.id)) ReplacedTag()
                    LinkTag(if (trackLink(track) == RowLink.Copy) RowLink.Copy else RowLink.Plain)
                }
            }
            Spacer(Modifier.height(if (full) 2.dp else 0.dp))
            // Дорожка и время не бледнеют: по ним и целятся.
            SeekSection(
                { progress },
                player,
                Modifier.flightBlock(flight).padding(horizontal = 24.dp),
                onGrab = { grabbed = it != null },
            )
            Spacer(Modifier.height(if (full) 8.dp else 4.dp))
            Box(Modifier.flightBlock(flight, faded)) {
                PlayerControls(queue, player, playSize = 72.dp, skipSize = 34.dp)
            }
            Spacer(Modifier.height(if (full) 20.dp else 12.dp))
            PlayerBottomRow(
                onLyrics = { showLyrics = true },
                onQueue = { showQueue = true },
                onMiniPlayer = onMiniPlayer,
                onDevices = { showSync = true },
                // Горит акцентом, пока связь есть.
                devicesTint = if (syncLinked) Pl.accent else Pl.text,
                modifier = Modifier.flightBlock(flight, faded),
            )
            // Место под спектр (он рисуется на листе); в прокрутке спектра нет.
            Spacer(
                Modifier.height(
                    when (layout) {
                        PlayerLayout.Full -> VISUALIZER_HEIGHT + 20.dp
                        PlayerLayout.Compact -> VISUALIZER_HEIGHT + 8.dp
                        PlayerLayout.Scroll -> 12.dp
                    },
                ),
            )
        }

        // Текст песни проявляется с лёгким сдвигом снизу, 220 мс; при закрытии плеера едет вместе с листом.
        AnimatedVisibility(
            visible = showLyrics,
            modifier = Modifier.graphicsLayer { translationY = (1f - flight.open) * size.height },
            enter = fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 12 },
            exit = fadeOut(tween(220, easing = FastOutSlowInEasing)) +
                slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it / 12 },
        ) {
            LyricsScreen(
                queue = queue,
                track = track,
                player = player,
                liked = liked.contains(track.id),
                onLike = { model.toggleLike(track) },
                onClose = { showLyrics = false },
                backEnabled = transition.targetState == EnterExitState.Visible,
            )
        }
    }

    if (showQueue) {
        QueueSheet(queue, player, model, onDismiss = { showQueue = false })
    }
    if (showSound) {
        SoundSheet(onDismiss = { showSound = false })
    }
    if (showSync) {
        SyncSheet(onDismiss = { showSync = false }, onOpenSettings = onOpenSyncSettings)
    }
    if (showShare) {
        ShareSheet(track, onDismiss = { showShare = false })
    }
}

/** Значок управления: сам значок `size`, зона нажатия не меньше 44 dp. */
@Composable
private fun ControlIcon(
    @DrawableRes icon: Int,
    size: Dp,
    tint: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Box(
        Modifier
            .size(maxOf(44.dp, size))
            .clip(RoundedCornerShape(11.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        PlIcon(icon, size, tint)
    }
}

// ------------------------------------------------------------ нижние листы

/**
 * «Настройки звука»: то же, что страница «Звук» в настройках (качество и
 * нормализация громкости), в нижнем листе. Смена качества перезапускает
 * играющий трек, лист остаётся открытым.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoundSheet(onDismiss: () -> Unit) {
    PlBottomSheet(onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
        ) {
            PlText(
                "Настройки звука",
                PlType.title,
                modifier = Modifier.padding(start = PAGE_INSET, end = PAGE_INSET, bottom = 14.dp),
            )
            SoundSettingsContent()
        }
    }
}

// ----------------------------------------------------------------- очередь

/** Подпись раздела очереди. */
@Composable
private fun QueueLabel(text: String) {
    PlText(text, PlType.caption, Pl.text2, Modifier.padding(horizontal = PAGE_INSET))
}

/**
 * Лист «Очередь» — как на десктопе: «Недавно играли» (до 20 треков, самые
 * свежие рядом с текущим, приглушены), «Сейчас играет» и один следующий трек
 * «Далее». При открытии лист прокручен к «Сейчас играет», прошлые треки выше.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(
    queue: QueueHolder.State,
    player: PlayerController?,
    model: AppViewModel,
    onDismiss: () -> Unit,
) {
    val playing = player?.isPlaying?.collectAsStateWithLifecycle()?.value ?: false
    val shuffle = player?.shuffle?.collectAsStateWithLifecycle()?.value ?: false
    val repeat = player?.repeatMode?.collectAsStateWithLifecycle()?.value ?: Player.REPEAT_MODE_OFF
    val session by QueueHolder.sessionHistory.collectAsStateWithLifecycle()
    val server by model.history.collectAsStateWithLifecycle()
    // Серверная история подгружается в фоне; ошибка тихая — просто нет третьего источника.
    LaunchedEffect(Unit) { if (server.days == null && !server.loading) model.loadHistory() }

    val now = queue.currentTrack()
    // Позиция нужна только дорожке играющей строки: читается при рисовании.
    val progress = rememberProgress(player, now)
    val next = remember(queue.current, queue.tracks, shuffle, repeat) {
        player?.nextIndex()?.let { queue.tracks.getOrNull(it) }
    }
    val before = remember(queue.current, queue.tracks, shuffle) {
        player?.previousIndices(QueueHolder.RECENT_LIMIT).orEmpty().mapNotNull { queue.tracks.getOrNull(it) }
    }
    val serverTracks = remember(server.days) {
        server.days.orEmpty().flatMap { it.groups }.flatMap { it.tracks }
    }
    val recent = remember(now?.id, session, before, serverTracks) {
        mergeRecent(now?.id, session, before, serverTracks, QueueHolder.RECENT_LIMIT)
    }
    // Лист открывается на «Сейчас играет»: выше метка, строки «Недавно играли» и отступ.
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (recent.isEmpty()) 0 else recent.size + 2,
    )
    val context = LocalContext.current

    PlBottomSheet(onDismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.88f)) {
            Column(Modifier.fillMaxSize()) {
                // Шапка: заголовок с подписью и «Перемешать» (в волне перемешивания нет).
                Row(
                    Modifier.fillMaxWidth().padding(start = PAGE_INSET, end = PAGE_INSET, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        PlText("Очередь", PlType.title)
                        PlText(
                            "${queue.title} · ${tracksCount(queue.tracks.size)}",
                            PlType.caption.copy(fontFeatureSettings = "tnum"),
                            Pl.text3,
                            maxLines = 1,
                        )
                    }
                    if (!queue.isWave) {
                        Choice("Перемешать", shuffle, { player?.toggleShuffle() }, icon = R.drawable.ic_shuffle)
                    }
                }
                if (now == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        PlText("Очередь пуста", PlType.bodyStrong, Pl.text2)
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                    ) {
                        if (recent.isNotEmpty()) {
                            item(key = "recent-label") {
                                QueueLabel("Недавно играли")
                                Spacer(Modifier.height(4.dp))
                            }
                            items(recent, key = { "recent:${it.id}" }) { item ->
                                QueueRow(
                                    item,
                                    current = false,
                                    soundOn = false,
                                    // Как на десктопе: есть в очереди — играем с него, иначе очередь из одного
                                    // трека с источником «История»; недоступному — подсказка.
                                    onClick = { player?.playFromHistory(context, item) },
                                    modifier = Modifier.alpha(0.6f),
                                )
                            }
                            item(key = "recent-gap") { Spacer(Modifier.height(16.dp)) }
                        }
                        item(key = "now") {
                            QueueLabel("Сейчас играет")
                            Spacer(Modifier.height(4.dp))
                            QueueRow(
                                now,
                                current = true,
                                soundOn = playing,
                                onClick = {},
                                played = { progress.value.fraction },
                            )
                        }
                        next?.let { upcoming ->
                            item(key = "next") {
                                Spacer(Modifier.height(16.dp))
                                QueueLabel("Далее")
                                Spacer(Modifier.height(4.dp))
                                // Играем с этого трека, очередь не пересоздаётся.
                                QueueRow(upcoming, current = false, soundOn = false, onClick = {
                                    // Один трек может стоять в очереди дважды: берём место «Следующего», а не первый такой же.
                                    player?.nextIndex()?.let { player.seekTo(it, 0) }
                                })
                            }
                        }
                    }
                }
            }
            // Затухание списка у нижнего края листа: цвет листа, поэтому ступеньки нет.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(Brush.verticalGradient(listOf(Pl.popover.copy(alpha = 0f), Pl.popover))),
            )
        }
    }
}

/**
 * Строка очереди 60 dp: обложка 44, название и исполнитель, длительность.
 * Играющий трек: подсветка, столбики на обложке, название акцентом и дорожка снизу.
 */
@Composable
private fun QueueRow(
    track: Track,
    current: Boolean,
    soundOn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    played: () -> Float = { 0f },
) {
    val link = trackLink(track)
    val ai = rememberIsAi(track)
    val links = rememberTrackLinks(track)
    Box(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .rowSurface(current)
            .then(if (!current) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Cover(track.artUrl("100x100"), track.id, 44.dp, Radius.cover)
                if (current) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(Radius.cover))
                            .background(Color.Black.copy(alpha = 0.5f)),
                    )
                    EqBars(24.dp, Color.White, soundOn)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                PlText(
                    track.displayTitle,
                    PlType.bodyMedium,
                    when {
                        current -> Pl.accentText
                        link != RowLink.Gone -> Pl.text
                        else -> Pl.textDisabled
                    },
                    maxLines = 1,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (track.explicit) ExplicitBadge()
                    if (ai) AiTag()
                    if (FckCensor.hasReplacement(track.id)) ReplacedTag()
                    LinkTag(link)
                    PlText(
                        track.artistNames,
                        PlType.secondary,
                        if (link != RowLink.Gone) Pl.text2 else Pl.textDisabled,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false).then(links.artists),
                    )
                }
            }
            track.durationMs?.let {
                Spacer(Modifier.width(12.dp))
                PlText(
                    formatDuration(it),
                    PlType.caption.copy(fontFeatureSettings = "tnum"),
                    Pl.text3,
                    textAlign = TextAlign.End,
                )
            }
        }
        // Дорожка начинается под названием: поле 10, обложка 44, зазор 12.
        if (current) {
            ThinRail(played, Modifier.align(Alignment.BottomStart).padding(start = 66.dp, end = 10.dp, bottom = 3.dp))
        }
    }
}
