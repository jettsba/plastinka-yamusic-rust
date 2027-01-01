package ru.plastinka.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.plastinka.R
import ru.plastinka.data.Prefs
import ru.plastinka.data.WaveActivity
import ru.plastinka.data.WaveDiversity
import ru.plastinka.data.WaveLanguage
import ru.plastinka.data.WaveMood
import ru.plastinka.data.WaveSettings

/** Четыре раздела меню «Моя волна»; порядок и подписи — как на десктопе. */
private enum class WaveSetting(val title: String) {
    Activity("Занятие"),
    Diversity("Характер"),
    Mood("Настроение"),
    Language("Язык"),
}

/** Вариант в листе выбора: подпись, выбран ли и какими станут настройки, если его нажать. */
private class WaveOption(val title: String, val selected: Boolean, val result: WaveSettings)

private fun WaveSetting.options(settings: WaveSettings, activities: List<WaveActivity>): List<WaveOption> =
    when (this) {
        WaveSetting.Activity -> listOf(WaveOption("Любое", settings.activity == null, settings.copy(activity = null))) +
            activities.map { WaveOption(it.name, settings.activity?.tag == it.tag, settings.copy(activity = it)) }
        WaveSetting.Diversity -> listOf(
            WaveOption("По умолчанию", settings.diversity == null, settings.copy(diversity = null)),
        ) + WaveDiversity.entries.map { WaveOption(it.title, settings.diversity == it, settings.copy(diversity = it)) }
        WaveSetting.Mood -> listOf(WaveOption("Любое", settings.mood == null, settings.copy(mood = null))) +
            WaveMood.entries.map { WaveOption(it.title, settings.mood == it, settings.copy(mood = it)) }
        WaveSetting.Language -> listOf(WaveOption("Любой", settings.language == null, settings.copy(language = null))) +
            WaveLanguage.entries.map { WaveOption(it.title, settings.language == it, settings.copy(language = it)) }
    }

/** Подложка элементов верхнего ряда волны: сквозь неё виден живой фон. */
internal const val WAVE_PLATE_ALPHA = 0.62f

/** Промежуток между таблетками листа. */
private val PILL_GAP = 6.dp

/** Сколько таблеток-заглушек в «Занятии», пока список грузится: «Любое» и пять занятий. */
private const val PLACEHOLDER_PILLS = 6

/** Самая широкая подпись среди обычных занятий: по ней размечаются заглушки. */
private const val PLACEHOLDER_CAPTION = "Просыпаюсь"

/**
 * Сколько таблеток в каждой строке, если их [count], самой широкой нужно [widest], а места —
 * [room] (перенос `grid` из `wave.rs`). Строк как можно меньше, таблетки поделены между ними
 * поровну, с разницей не больше одной.
 */
internal fun choiceRows(count: Int, widest: Float, room: Float, gap: Float): List<Int> {
    val perRow = (count downTo 1).firstOrNull { it * (widest + gap) - gap <= room } ?: 1
    val rows = maxOf(1, (count + perRow - 1) / perRow)
    val base = count / rows
    val extra = count % rows
    return List(rows) { if (it < extra) base + 1 else base }
}

/**
 * Таблетка в верхнем ряду волны: выбранные настройки (или источник очереди [label]) и стрелка
 * вниз, нажатие открывает лист настроек. [onClose] — рядом крестик «Запустить волну».
 */
@Composable
internal fun WaveSettingsButton(
    model: AppViewModel,
    player: PlayerController?,
    modifier: Modifier = Modifier,
    label: String? = null,
    onClose: (() -> Unit)? = null,
) {
    val settings = Prefs.waveSettings
    // Список занятий грузится при показе кнопки, чтобы меню открывалось сразу полным;
    // не загрузился — повторяется при следующем показе.
    LaunchedEffect(Unit) { model.loadWaveStations() }
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Radius.control)
    val plate = Pl.surface1.copy(alpha = WAVE_PLATE_ALPHA)

    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Длинная подпись обрезается в одну строку и не выдавливает крестик.
        Row(
            Modifier
                .weight(1f, fill = false)
                .height(36.dp)
                .clip(shape)
                .background(plate)
                .clickable(role = Role.Button) { open = true }
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlIcon(R.drawable.ic_wave, 16.dp, Pl.text2)
            PlText(
                label ?: settings.label(),
                PlType.secondaryMedium,
                modifier = Modifier.weight(1f, fill = false),
                maxLines = 1,
            )
            PlIcon(R.drawable.ic_chevron_down, 16.dp, Pl.text2)
        }
        if (onClose != null) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(shape)
                    .background(plate)
                    .clickable(role = Role.Button, onClick = onClose)
                    .semantics { contentDescription = "Запустить волну" },
                contentAlignment = Alignment.Center,
            ) {
                PlIcon(R.drawable.ic_close, 16.dp, Pl.text)
            }
        }
    }
    if (open) WaveSettingsSheet(settings, model, player, onDismiss = { open = false })
}

/**
 * Меню «Моя волна»: нижний лист со всеми разделами подряд. Выбор сразу запускает новую
 * волну, а лист остаётся открытым (как меню на десктопе): можно сменить несколько настроек.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WaveSettingsSheet(
    settings: WaveSettings,
    model: AppViewModel,
    player: PlayerController?,
    onDismiss: () -> Unit,
) {
    val stations by model.waveStations.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val choose = { next: WaveSettings -> model.changeWaveSettings(player, next) }
    val loading = stations is AppViewModel.WaveStations.Loading
    val activities = when (val s = stations) {
        is AppViewModel.WaveStations.Ready -> s.list
        // Занятия не загрузились, но одно было выбрано раньше: его можно хотя бы увидеть.
        else -> listOfNotNull(settings.activity)
    }
    // Раздел «Занятие» скрыт, если список не загрузился, а выбора в нём нет.
    val activityShown = loading || activities.isNotEmpty()
    PlBottomSheet(onDismiss, sheetState) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val room = maxWidth - 32.dp
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                PlText("Моя волна", PlType.title)
                for (setting in WaveSetting.entries) {
                    if (setting == WaveSetting.Activity && !activityShown) continue
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlText(setting.title, PlType.secondaryMedium, Pl.text2)
                        if (setting == WaveSetting.Activity && loading) {
                            PlaceholderRows(room)
                        } else {
                            val options = setting.options(settings, activities)
                            EvenRows(rememberChoiceRows(options.map { it.title }, room)) { index, cell ->
                                options.getOrNull(index)?.let { option ->
                                    Choice(option.title, option.selected, { choose(option.result) }, cell)
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlText("Выбор сразу запускает новую волну", PlType.caption, Pl.text3, Modifier.weight(1f))
                    // Один сброс на все настройки: обычная «Моя волна».
                    PlButton(
                        "Сбросить",
                        kind = ButtonKind.OnCard,
                        height = 36.dp,
                        enabled = !settings.isDefault,
                        onClick = { choose(WaveSettings()) },
                    )
                }
            }
        }
    }
}

/** Разбиение подписей по строкам шириной [room]: ширину самой широкой меряем стилем таблетки. */
@Composable
private fun rememberChoiceRows(captions: List<String>, room: Dp): List<Int> {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = PlType.secondaryMedium
    return remember(captions, room, density, measurer) {
        with(density) {
            val widest = captions.maxOfOrNull { measurer.measure(it, style, maxLines = 1).size.width } ?: 0
            choiceRows(captions.size, widest + (CHOICE_PAD * 2).toPx(), room.toPx(), PILL_GAP.toPx())
        }
    }
}

/** Строки равных ячеек на всю ширину: в строке [rows] ячеек, [cell] получает номер по порядку. */
@Composable
private fun EvenRows(rows: List<Int>, cell: @Composable (Int, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(PILL_GAP)) {
        var start = 0
        for (count in rows) {
            val first = start
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PILL_GAP)) {
                repeat(count) { cell(first + it, Modifier.weight(1f)) }
            }
            start += count
        }
    }
}

/** Пустые ячейки той же высоты, пока занятия грузятся: лист не прыгает, когда они придут. */
@Composable
private fun PlaceholderRows(room: Dp) {
    val fill = Pl.surface3
    EvenRows(rememberChoiceRows(List(PLACEHOLDER_PILLS) { PLACEHOLDER_CAPTION }, room)) { _, cell ->
        Box(cell.height(36.dp).clip(RoundedCornerShape(Radius.control)).background(fill))
    }
}
