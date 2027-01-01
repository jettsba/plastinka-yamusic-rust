package ru.plastinka.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import java.time.LocalDate
import kotlin.math.roundToInt
import ru.plastinka.data.HEAT_ROW_LABELS
import ru.plastinka.data.HeatGrid
import ru.plastinka.data.heatDate
import ru.plastinka.data.heatDayInfo
import ru.plastinka.data.heatDuration
import ru.plastinka.data.heatFit
import ru.plastinka.data.heatGrid
import ru.plastinka.data.heatSummary
import ru.plastinka.data.heatYears

/** Клетка на шкале; на карте она чуть больше или меньше, чтобы столбцы встали целиком. */
private val CELL = 11.dp
private val GAP = 3.dp
private val CORNER = 3.dp
private val ROW_LABELS_WIDTH = 24.dp

/** Цвета уровней 0..4: нейтральный (на карточке surface2) и акцент с альфой 0,25 / 0,5 / 0,75 / 1. */
@Composable
private fun heatColors(): List<Color> {
    val accent = Pl.accent
    return listOf(
        Pl.surface4,
        accent.copy(alpha = 0.25f),
        accent.copy(alpha = 0.5f),
        accent.copy(alpha = 0.75f),
        accent,
    )
}

/**
 * Карточка «Карта прослушиваний»: слева итог года или выбранного дня, справа кнопки
 * годов (если лет больше одного), ниже карта в горизонтальной прокрутке и шкала цветов.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListenHeatmapCard(days: Map<LocalDate, Long>, today: LocalDate) {
    var chosen by remember { mutableStateOf<Int?>(null) }
    var selected by remember { mutableStateOf<LocalDate?>(null) }
    val years = remember(days, today) { heatYears(days, today) }
    // Выбранный год пропал из списка (данные сброшены): возвращаемся к текущему.
    val year = chosen?.takeIf { it in years } ?: today.year
    val grid = remember(days, year, today) { heatGrid(days, year, today) }
    val colors = heatColors()
    Column(
        Modifier
            .padding(horizontal = PAGE_INSET)
            .fillMaxWidth()
            .island(Pl.surface2, Radius.card)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val cell = grid.cells.firstOrNull { it.date == selected && !it.future }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val spoken = if (cell != null) heatDayInfo(cell.date, cell.secs) else heatSummary(year, grid.total)
            Column(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
                PlText(heatDuration(cell?.secs ?: grid.total), PlType.bodyStrong, maxLines = 1)
                PlText(if (cell != null) heatDate(cell.date) else "за $year год", PlType.caption, Pl.text3, maxLines = 1)
            }
            // Годы справа в том же ряду; много лет — ряд прокручивается.
            if (years.size > 1) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (item in years) {
                            Choice(item.toString(), selected = item == year, onClick = {
                                chosen = item
                                selected = null
                            })
                        }
                    }
                }
            }
        }
        // Второе нажатие на тот же день возвращает итог года.
        HeatMap(grid, colors, selected, year, today) { selected = it.takeIf { day -> day != selected } }
        // Не влезли рядом (узкий экран) — шкала целиком уходит на строку ниже.
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlText(heatDayInfo(null, 0L), PlType.secondary, Pl.text2, Modifier.align(Alignment.CenterVertically), maxLines = 1)
            Row(
                Modifier.align(Alignment.CenterVertically),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlText("Меньше", PlType.caption, Pl.text3, maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                    for (color in colors) {
                        Box(Modifier.size(CELL).clip(RoundedCornerShape(CORNER)).background(color))
                    }
                }
                PlText("Больше", PlType.caption, Pl.text3, maxLines = 1)
            }
        }
    }
}

/** Подписи строк слева (не прокручиваются) и прокручиваемая карта: подписи месяцев и клетки. */
@Composable
private fun HeatMap(
    grid: HeatGrid,
    colors: List<Color>,
    selected: LocalDate?,
    year: Int,
    today: LocalDate,
    onSelect: (LocalDate) -> Unit,
) {
    val scroll = rememberScrollState()
    val line = with(LocalDensity.current) { PlType.caption.lineHeight.toDp() }
    val outline = Pl.text
    val futureColor = Pl.surface4.copy(alpha = 0.4f)
    val byPlace = remember(grid) { grid.cells.associateBy { it.col * 7 + it.row } }
    BoxWithConstraints {
        val (shown, step) = heatFit((maxWidth - ROW_LABELS_WIDTH).value, CELL.value, GAP.value, grid.columns)
        val pitch = step.dp
        val side = pitch - GAP
        val gridWidth = pitch * grid.columns - GAP
        val pitchPx = with(LocalDensity.current) { pitch.toPx() }
        // Текущий год: столбец сегодняшнего дня виден у правого края с запасом в 2 столбца;
        // прошлые годы — к концу. Ждём кадр, пока карта разложится.
        LaunchedEffect(year, grid.columns, shown, pitchPx) {
            withFrameNanos { }
            val todayCol = grid.cells.firstOrNull { it.date == today }?.col
            val target = if (todayCol != null) ((todayCol + 3 - shown) * pitchPx).roundToInt() else scroll.maxValue
            scroll.scrollTo(target.coerceIn(0, scroll.maxValue))
        }
        Row {
            Box(Modifier.padding(top = line).width(ROW_LABELS_WIDTH).height(pitch * 7 - GAP)) {
                for ((row, text) in HEAT_ROW_LABELS) {
                    // Подпись по центру своей строки клеток.
                    PlText(text, PlType.caption, Pl.text3, Modifier.offset(y = pitch * row + (side - line) / 2), maxLines = 1)
                }
            }
            Column(Modifier.weight(1f).horizontalScroll(scroll)) {
                Box(Modifier.height(line).width(gridWidth)) {
                    for (label in grid.labels) {
                        PlText(label.text, PlType.caption, Pl.text3, Modifier.offset(x = pitch * label.col), maxLines = 1)
                    }
                }
                Canvas(
                    Modifier
                        .width(gridWidth)
                        .height(pitch * 7 - GAP)
                        .pointerInput(byPlace, pitch) {
                            detectTapGestures { tap ->
                                val col = (tap.x / pitchPx).toInt()
                                val row = (tap.y / pitchPx).toInt()
                                byPlace[col * 7 + row]?.takeIf { !it.future }?.let { onSelect(it.date) }
                            }
                        },
                ) {
                    val cellSize = Size(side.toPx(), side.toPx())
                    val radius = CornerRadius(CORNER.toPx())
                    for (cell in grid.cells) {
                        val topLeft = Offset(cell.col * pitchPx, cell.row * pitchPx)
                        val color = if (cell.future) futureColor else colors.getOrElse(cell.level) { colors.first() }
                        drawRoundRect(color, topLeft, cellSize, radius)
                        if (cell.date == selected) {
                            drawRoundRect(outline, topLeft, cellSize, radius, style = Stroke(1.5.dp.toPx()))
                        }
                    }
                }
            }
        }
    }
}
