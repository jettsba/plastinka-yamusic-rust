package ru.plastinka.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.plastinka.R
import ru.plastinka.data.HistoryContext
import ru.plastinka.data.PlayLog
import ru.plastinka.data.Prefs
import ru.plastinka.data.markLiked
import ru.plastinka.data.mergeHistory
import ru.plastinka.data.todayLocal
import ru.plastinka.datasync.HistorySyncHolder
import ru.plastinka.datasync.mergeShared

/**
 * Экран «История»: серверная история и локальный журнал, по дням, свежие
 * сверху. Серверная часть обновляется при каждом открытии, возвращении на
 * передний план и жестом «потянуть вниз». Сервер не ответил, а показать есть
 * что — тихая подпись с «Повторить»; полноэкранная ошибка — только если пусто.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(model: AppViewModel, player: PlayerController?, onBack: () -> Unit) {
    val server by model.history.collectAsStateWithLifecycle()
    val library by model.library.collectAsStateWithLifecycle()
    val local by PlayLog.plays.collectAsStateWithLifecycle()
    val shared by HistorySyncHolder.ui.collectAsStateWithLifecycle()
    val models by model.sharedTracks.collectAsStateWithLifecycle()
    val playing = rememberPlayingState(player)
    val syncOn = Prefs.historySync
    // Модели треков чужих журналов догружаются пачкой; повторно не запрашиваются.
    val remoteIds = remember(shared.devices) { shared.devices.flatMap { d -> d.plays.map { it.trackId } }.distinct() }
    LaunchedEffect(remoteIds, syncOn) { if (syncOn) model.loadSharedTracks(remoteIds) }
    // Серверная история — при каждом открытии экрана и возвращении приложения на передний план.
    LifecycleResumeEffect(Unit) {
        model.loadHistory()
        onPauseOrDispose { }
    }

    val journal = remember(local, shared.devices, models, syncOn) {
        if (syncOn) mergeShared(local, shared.devices, models) else local
    }
    val uid = library.account?.uid
    // Свой плейлист «Мне нравится» с сервера показывается как «Мне нравится».
    val serverDays = remember(server.days, uid) {
        val days = server.days.orEmpty()
        if (uid != null) markLiked(days, uid) else days
    }
    val days = remember(serverDays, journal) { mergeHistory(serverDays, journal) }
    // Нажатие на трек играет очередь его группы с этого трека (как на десктопе).
    val rows = remember(days) { historyRows(days, todayLocal()) }

    Column(Modifier.fillMaxSize()) {
        BackBar(onBack)
        PageTitle("История")
        val error = server.error
        val nothing = rows.isEmpty() && server.days == null
        val syncError = shared.error?.takeIf { syncOn }
        if (rows.isNotEmpty() && error != null) {
            StaleNote("Не удалось обновить историю с сервера. $error.") { model.loadHistory() }
        }
        // Тихая подпись о журналах других устройств: серверная ошибка главнее, строка одна.
        if (rows.isNotEmpty() && error == null && syncError != null) {
            StaleNote("Не удалось обновить историю с других устройств. ${syncError.text}.") {
                HistorySyncHolder.requestFull()
            }
        }
        when {
            nothing && error != null ->
                ErrorState("Не удалось загрузить историю. $error.") { model.loadHistory() }
            nothing -> LoadingBox()
            else -> PullToRefreshBox(
                isRefreshing = server.loading,
                onRefresh = { model.loadHistory() },
                modifier = Modifier.fillMaxSize(),
            ) {
                if (rows.isEmpty()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        EmptyState(R.drawable.ic_history, "Пока ничего нет", "Здесь появятся треки, которые вы слушали")
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(rows.size, key = { index -> rows.getOrNull(index)?.key ?: "n$index" }) { index ->
                            val playFromList = rememberListPlayer(player)
                            when (val row = rows.getOrNull(index)) {
                                is HistoryRow.Header -> PlText(
                                    row.label,
                                    PlType.title,
                                    modifier = Modifier.padding(start = PAGE_INSET, end = PAGE_INSET, top = 18.dp, bottom = 6.dp),
                                )
                                is HistoryRow.Context -> ContextRow(row)
                                is HistoryRow.Item -> TrackRow(
                                    row.track,
                                    current = row.track.id == playing.currentId,
                                    soundOn = playing.soundOn,
                                    liked = playing.liked.contains(row.track.id),
                                    onClick = {
                                        playFromList(
                                            row.queue,
                                            row.queueIndex,
                                            HistoryContext.History.label,
                                            HistoryContext.History,
                                        )
                                    },
                                    onLike = { model.toggleLike(row.track) },
                                    caption = row.device,
                                )
                                null -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Тихая подпись о несвежей истории и «Повторить». */
@Composable
private fun StaleNote(text: String, onRetry: () -> Unit) {
    Row(
        Modifier.padding(horizontal = PAGE_INSET),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlText(text, PlType.secondary, Pl.text2, modifier = Modifier.weight(1f, fill = false))
        // Своя высота: зона нажатия не меньше 40 dp.
        MoreLink("Повторить", onRetry, Modifier.heightIn(min = 40.dp).wrapContentHeight())
    }
}

/** Плитка и подпись контекста группы: строка 40 dp, обложка 40. */
@Composable
private fun ContextRow(row: HistoryRow.Context) {
    val context = row.context
    val open = LocalOpenRoute.current
    val route = historyContextRoute(context, row.first?.coverUri)
    val shape = RoundedCornerShape(Radius.cover)
    Row(
        Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .height(40.dp)
            .rowSurface(current = false)
            .then(if (route != null && open != null) Modifier.clickable { open(route) } else Modifier)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (context) {
            HistoryContext.Wave -> Box(
                Modifier.size(40.dp).clip(shape).background(Pl.accentSoft),
                contentAlignment = Alignment.Center,
            ) { PlIcon(R.drawable.ic_wave, 20.dp, Pl.accent) }
            HistoryContext.Liked -> GradientHeart(40.dp, Radius.cover, 20.dp)
            HistoryContext.History -> Box(
                Modifier.size(40.dp).clip(shape).background(Pl.surface3),
                contentAlignment = Alignment.Center,
            ) { PlIcon(R.drawable.ic_history, 20.dp, Pl.text2) }
            else -> row.first?.let { Cover(it.artUrl("100x100"), it.id, 40.dp, Radius.cover) }
                ?: Box(Modifier.size(40.dp).clip(shape).background(Pl.surface3))
        }
        Spacer(Modifier.width(12.dp))
        PlText(context.label, PlType.secondaryStrong, Pl.text2, Modifier.weight(1f), maxLines = 1)
    }
}

/** Страница, которую открывает строка контекста; у волны, «Истории» и прочего нажатия нет. */
internal fun historyContextRoute(context: HistoryContext, cover: String?): CollectionRoute? = when (context) {
    is HistoryContext.Album -> CollectionRoute.Album(context.id, context.title, cover)
    is HistoryContext.Artist -> CollectionRoute.Artist(context.id, context.name, cover)
    is HistoryContext.Playlist -> {
        val uid = context.uid.toLongOrNull()
        val kind = context.kind.toLongOrNull()
        if (uid != null && kind != null) CollectionRoute.Playlist(uid, kind, context.title, cover) else null
    }
    HistoryContext.Liked -> CollectionRoute.Liked
    HistoryContext.Wave, HistoryContext.History, is HistoryContext.Other -> null
}
