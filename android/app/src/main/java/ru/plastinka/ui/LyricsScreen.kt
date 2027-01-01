package ru.plastinka.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import ru.plastinka.PlastinkaApp
import ru.plastinka.R
import ru.plastinka.data.LrcParser
import ru.plastinka.data.LyricLine
import ru.plastinka.data.Lyrics
import ru.plastinka.data.LyricsException
import ru.plastinka.data.LyricsResult
import ru.plastinka.data.LyricsSource
import ru.plastinka.data.isGeniusPageUrl
import ru.plastinka.data.Track
import ru.plastinka.playback.QueueHolder

/** Сколько ждать после того, как пользователь отпустил список, прежде чем вернуть автопрокрутку. */
private const val RESUME_AFTER_TOUCH_MS = 3000L

/** Как часто опрашиваем позицию плеера для якоря подсветки (как на десктопе). */
private const val ANCHOR_POLL_MS = 200L

/** Смена цвета строки и подводка звучащей строки длятся одинаково, мс. */
private const val LINE_MOVE_MS = 420

/** Где стоит звучащая строка: доля высоты списка сверху. */
private const val LINE_FOCUS = 0.3f

/** Что показывает экран текста. */
private sealed interface LyricsUi {
    data object Loading : LyricsUi
    data class Loaded(val result: LyricsResult) : LyricsUi
    data class Failed(val message: String) : LyricsUi
}

/**
 * Доля белого у строки на расстоянии [distance] строк от звучащей: чем дальше, тем бледнее.
 * Пока список листают ([free]), все, кроме звучащей, читаются одинаково.
 */
internal fun lineShare(distance: Int, free: Boolean): Float = when {
    distance <= 0 -> 1f
    free -> 0.72f
    distance == 1 -> 0.66f
    distance == 2 -> 0.54f
    distance == 3 -> 0.43f
    else -> 0.37f
}

/** Расстояние строки [index] от звучащей [active]; пока не звучит ни одна (-1), ближняя — первая. */
internal fun lineDistance(index: Int, active: Int): Int = if (active < 0) index + 1 else abs(index - active)

/** «Синхронный текст · Яндекс» или «Текст · LRCLib». */
internal fun lyricsSourceLabel(lyrics: Lyrics): String =
    (if (lyrics.synced != null) "Синхронный текст" else "Текст") + " · " + lyrics.source.title

/**
 * Экран текста песни поверх плеера. Системное «назад» и стрелка
 * вниз закрывают его. Текст грузится для текущего трека; при смене трека
 * загрузка прежнего отменяется, его ответ не показывается.
 */
@Composable
internal fun LyricsScreen(
    queue: QueueHolder.State,
    track: Track,
    player: PlayerController?,
    liked: Boolean,
    onLike: () -> Unit,
    onClose: () -> Unit,
    // Выключается на время анимации закрытия: уходящий экран не перехватывает «назад».
    backEnabled: Boolean = true,
) {
    BackHandler(enabled = backEnabled, onBack = onClose)
    val links = rememberTrackLinks(track)
    val context = LocalContext.current
    val repo = (context.applicationContext as PlastinkaApp).lyrics
    var attempt by remember { mutableIntStateOf(0) }
    // Состояние привязано к треку и попытке: смена трека сбрасывает его сразу,
    // без кадра со старым текстом.
    var state by remember(track.id, attempt) {
        mutableStateOf<LyricsUi>(repo.cached(track.id)?.let { LyricsUi.Loaded(it) } ?: LyricsUi.Loading)
    }
    LaunchedEffect(track.id, attempt) {
        if (state !is LyricsUi.Loading) return@LaunchedEffect
        state = try {
            // У недоступного трека с копией текст Яндекса берётся у копии (как `lyrics_source` на десктопе).
            // Подсказка тоже копии (у оригинала текст другой); копия не загружена в этом сеансе — «неизвестно».
            val relink = (context.applicationContext as PlastinkaApp).relink
            val copyId = relink.playingCopy(track)?.id
            val hint = if (copyId != null) relink.copyTrack(copyId)?.lyrics else track.lyrics
            LyricsUi.Loaded(repo.load(track, copyId ?: track.id, hint))
        } catch (e: CancellationException) {
            throw e
        } catch (e: LyricsException) {
            LyricsUi.Failed(e.message ?: "Не удалось загрузить текст")
        }
    }
    val progress by rememberProgress(player, track)
    // Пока тянут дорожку, строки и кнопки бледнеют: видно только место в песне.
    var grabbed by remember { mutableStateOf(false) }
    val fade = rememberGrabFade(grabbed)
    val faded = Modifier.graphicsLayer { alpha = fade.value }
    // Свайп вниз закрывает текст (не весь плеер): за пальцем едет сам экран текста.
    val dismiss = rememberSwipeOffset()
    val fling = with(LocalDensity.current) { SWIPE_FLING_VELOCITY.toPx() }
    val dismissScroll = remember(dismiss, fling) { dismissDownNestedScroll(dismiss, fling, onClose) }

    Box(
        Modifier
            .dismissDownDraggable(dismiss, onClose)
            .nestedScroll(dismissScroll)
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        // Единый фон под текстом и под кнопками: плашки под ними не нужны.
        CoverBackdrop(track, scrim = 0.6f)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // Шапка: «вниз», мини-обложка, название и исполнитель, сердце.
            Row(
                faded.fillMaxWidth().padding(top = 8.dp).height(44.dp).padding(start = 10.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(11.dp)).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    PlIcon(R.drawable.ic_chevron_down, 28.dp, Pl.text)
                }
                Spacer(Modifier.width(4.dp))
                Cover(track.coverUrl("100x100"), track.id, 44.dp, Radius.cover)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    PlText(track.displayTitle, PlType.bodyStrong, modifier = links.title, maxLines = 1)
                    PlText(track.artistNames, PlType.secondary, Color.White.copy(alpha = 0.78f), links.artists, maxLines = 1)
                }
                HeartButton(liked, onLike, 24.dp)
            }

            // Строки растворяются маской прозрачности самих строк, а не плашкой поверх фона:
            // фон под текстом и кнопками един.
            Box(faded.weight(1f).fillMaxWidth().fadeEdges(LYRICS_FADE_TOP, LYRICS_FADE_BOTTOM)) {
                when (val ui = state) {
                    LyricsUi.Loading -> Box(Modifier.align(Alignment.Center)) { LoadingBox() }
                    is LyricsUi.Failed -> Box(Modifier.align(Alignment.Center)) {
                        EmptyState(R.drawable.ic_lyrics, "Не удалось получить текст", ui.message) {
                            PlButton(
                                "Повторить",
                                kind = ButtonKind.Secondary,
                                height = 44.dp,
                                icon = R.drawable.ic_retry,
                            ) { attempt++ }
                        }
                    }
                    is LyricsUi.Loaded -> when (val result = ui.result) {
                        is LyricsResult.Found -> key(track.id) {
                            val lyrics = result.lyrics
                            val synced = lyrics.synced
                            if (synced != null) {
                                SyncedLyrics(synced, player) { ms -> player?.seekTo(ms) }
                            } else {
                                PlainLyrics(lyrics.plain.orEmpty())
                            }
                        }
                        LyricsResult.Instrumental -> Box(Modifier.align(Alignment.Center)) {
                            EmptyState(R.drawable.ic_lyrics, "Инструментал", "В этом треке нет слов")
                        }
                        LyricsResult.Missing -> Box(Modifier.align(Alignment.Center)) {
                            EmptyState(R.drawable.ic_lyrics, "Текста нет", "Для этого трека текст не нашёлся")
                        }
                    }
                }
            }

            val found = ((state as? LyricsUi.Loaded)?.result as? LyricsResult.Found)?.lyrics
            Column(Modifier.padding(horizontal = 28.dp)) {
                // Строка подписи держит высоту всегда: вёрстка не прыгает при загрузке.
                // 40 dp — зона нажатия ссылки «Открыть».
                Row(faded.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    found?.let { lyrics ->
                        PlText(lyricsSourceLabel(lyrics), PlType.caption, Color.White.copy(alpha = 0.72f), maxLines = 1)
                        // Ссылка на страницу песни (только Genius); адрес проверяется ещё раз.
                        val page = lyrics.url?.takeIf { lyrics.source == LyricsSource.Genius && isGeniusPageUrl(it) }
                        if (page != null) {
                            Box(
                                Modifier
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(Radius.control))
                                    .clickable(role = Role.Button) { openUrl(context, page) }
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                PlText("Открыть", PlType.captionStrong, Color.White, maxLines = 1)
                            }
                        }
                    }
                }
                SeekSection({ progress }, player, onGrab = { grabbed = it != null })
            }
            Spacer(Modifier.height(12.dp))
            // Кнопки всегда цвета акцента: VibeColorizer их не красит.
            Box(faded) { PlayerControls(queue, player, playSize = 60.dp, skipSize = 28.dp) }
            Spacer(Modifier.height(35.dp))
        }
    }
}

/** Высота растворения строк у верхнего и нижнего краёв. */
private val LYRICS_FADE_TOP = 48.dp
private val LYRICS_FADE_BOTTOM = 96.dp

/** Отступ над первой строкой: в покое она не попадает в растворение. */
private val LYRICS_TOP = 48.dp

/**
 * Верхний и нижний края содержимого уходят в прозрачность: слой рисуется отдельно, поверх
 * него маски `DstIn`. Фон за ним не затемняется.
 */
private fun Modifier.fadeEdges(top: Dp, bottom: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        // Маска на весь слой: между краями она непрозрачна и строк не трогает.
        val from = (top.toPx() / size.height).coerceIn(0f, 0.5f)
        val to = 1f - (bottom.toPx() / size.height).coerceIn(0f, 0.5f)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                from to Color.Black,
                to to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/** Несинхронный текст: прокручиваемый, без подсветки. */
@Composable
private fun PlainLyrics(text: String) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 28.dp, end = 28.dp, top = LYRICS_TOP, bottom = 48.dp),
    ) {
        PlText(text, PlType.lyrics, Color.White.copy(alpha = 0.72f))
    }
}

/**
 * Синхронный текст: звучащая строка белая, остальные тем бледнее, чем дальше от неё;
 * список плавно подводит её к [LINE_FOCUS] высоты, нажатие на строку перематывает.
 *
 * Пока пользователь держит или листает список, автопрокрутка молчит; через
 * [RESUME_AFTER_TOUCH_MS] после того, как он убрал палец (и затих инерционный
 * скролл), текущая строка возвращается на место. Смена строки в это время не
 * прерывает листание, но возврат уже идёт к новой строке.
 */
@Composable
private fun SyncedLyrics(lines: List<LyricLine>, player: PlayerController?, onSeek: (Long) -> Unit) {
    val listState = rememberLazyListState()
    var viewport by remember { mutableIntStateOf(0) }
    var touching by remember { mutableStateOf(false) }
    var touchEnd by remember { mutableLongStateOf(0L) }
    // Пока список листают руками, строки читаются одинаково. Одно касание это не включает.
    var free by remember { mutableStateOf(false) }
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) {
        if (dragged) free = true
    }
    // Якорь по часам: позиция плеера раз в 200 мс; между опросами строку ведёт таймер.
    var anchor by remember(lines) { mutableStateOf(LyricsAnchor(0, SystemClock.elapsedRealtime(), false)) }
    LaunchedEffect(lines, player) {
        while (true) {
            val now = SystemClock.elapsedRealtime()
            val playing = player != null && player.isPlaying.value && !player.buffering.value
            val position = player?.positionMs ?: 0L
            // Якорь меняем при смене «играет» или расхождении с прогнозом: таймер не сбрасывается зря.
            if (anchorStale(anchor, now, position, playing)) anchor = LyricsAnchor(position, now, playing)
            delay(ANCHOR_POLL_MS)
        }
    }
    var active by remember(lines) { mutableIntStateOf(-1) }
    LaunchedEffect(lines, anchor) {
        while (true) {
            val pos = positionAt(anchor, SystemClock.elapsedRealtime())
            active = LrcParser.activeLine(lines, pos) ?: -1
            if (!anchor.playing) return@LaunchedEffect
            val wait = untilNextMs(lines, pos) ?: return@LaunchedEffect
            // Ровно до начала следующей строки.
            delay(wait.coerceAtLeast(1))
        }
    }

    LaunchedEffect(active, touching, touchEnd, viewport) {
        if (viewport <= 0 || touching) return@LaunchedEffect
        val wait = touchEnd + RESUME_AFTER_TOUCH_MS - SystemClock.uptimeMillis()
        if (wait > 0) delay(wait)
        while (listState.isScrollInProgress) delay(100)
        // Снимается вместе с возвратом, в том числе на паузе и до первой строки.
        free = false
        if (active >= 0) listState.scrollLineTo(active, (viewport * LINE_FOCUS).roundToInt())
    }

    // Снизу столько, чтобы и последняя строка могла встать на место звучащей.
    val bottomPadding = with(LocalDensity.current) { (viewport * (1f - LINE_FOCUS)).toDp() }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewport = it.height }
            // Следим за пальцем, ничего не перехватывая.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val pressed = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                        if (pressed != touching) {
                            touching = pressed
                            if (!pressed) touchEnd = SystemClock.uptimeMillis()
                        }
                    }
                }
            },
        contentPadding = PaddingValues(
            start = 28.dp,
            end = 28.dp,
            top = LYRICS_TOP,
            bottom = bottomPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(lines) { index, line ->
            if (line.text.isEmpty()) {
                // Пауза: просто зазор.
                Spacer(Modifier.height(19.dp))
            } else {
                val share = lineShare(lineDistance(index, active), free)
                val color by animateColorAsState(
                    Color.White.copy(alpha = share),
                    tween(LINE_MOVE_MS),
                    label = "lyric-line",
                )
                PlText(
                    line.text,
                    PlType.lyrics,
                    color,
                    Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            // Явный выбор строки: автопрокрутка не ждёт паузы после касания.
                            touchEnd = 0L
                            free = false
                            onSeek(line.timeMs)
                            // Строка загорается сразу, не дожидаясь опроса.
                            anchor = LyricsAnchor(
                                line.timeMs,
                                SystemClock.elapsedRealtime(),
                                player != null && player.isPlaying.value && !player.buffering.value,
                            )
                        },
                )
            }
        }
    }
}

/** Подвести строку `index` к высоте `targetPx` от верха списка. */
private suspend fun LazyListState.scrollLineTo(index: Int, targetPx: Int) {
    var info = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (info == null) {
        // Строки нет на экране: сначала доводим её в видимую область.
        animateScrollToItem(index)
        info = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    }
    animateScrollBy((info.offset - targetPx).toFloat(), tween(LINE_MOVE_MS, easing = FastOutSlowInEasing))
}
