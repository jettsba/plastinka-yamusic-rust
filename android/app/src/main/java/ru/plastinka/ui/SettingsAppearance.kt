package ru.plastinka.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import ru.plastinka.R
import ru.plastinka.data.Prefs

/** «Оформление»: тема (режим и 12 семейств), акцент (готовый или свой), плеер, предпросмотр. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val tone = rememberWindowTone()
    SettingsPageScaffold("Оформление", onBack) {
        SettingCards {
            SettingCard {
                SettingHead("Тема", themeSummary(ThemeState.family, ThemeState.mode, tone))
                Spacer(Modifier.height(12.dp))
                Segmented(
                    items = ThemeMode.entries.map { modeLabel(it) },
                    selected = ThemeState.mode.ordinal,
                    onSelect = { index -> ThemeMode.entries.getOrNull(index)?.let(ThemeState::selectMode) },
                    plate = true,
                    fill = true,
                )
                Spacer(Modifier.height(12.dp))
                // Сетка 12 семейств по три в ряд; миниатюры в текущем тоне.
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (line in Family.entries.chunked(THEME_COLUMNS)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (family in line) {
                                ThemeCard(family, tone, Modifier.weight(1f))
                            }
                            // Неполный последний ряд не растягивает карточки.
                            repeat(THEME_COLUMNS - line.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            SettingCard {
                SettingHead("Акцент", "${AccentState.title} — кнопки, выбранный трек, ползунки")
                Spacer(Modifier.height(12.dp))
                // 8 готовых и «свой»: девять кружков переходят на вторую строку.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (accent in Accent.entries) {
                        Swatch(
                            fill = accent.color,
                            description = accent.title,
                            selected = AccentState.custom == null && AccentState.preset == accent,
                            onClick = { AccentState.selectPreset(accent) },
                        )
                    }
                    CustomSwatch(onClick = { picking = true })
                }
            }
            ToggleCard(
                title = "Визуализатор",
                hint = "Спектр звука в плеере",
                checked = Prefs.visualizer,
                onChange = Prefs::changeVisualizer,
                details = if (Prefs.visualizer) {
                    { SpectrumPreview() }
                } else {
                    null
                },
            )
            ToggleCard(
                title = "Размытая обложка в плеере",
                hint = "Фон полноэкранного плеера",
                checked = Prefs.blurCover,
                onChange = Prefs::changeBlurCover,
            )
            if (Pip.isSupported(LocalContext.current)) {
                ToggleCard(
                    title = "Мини-плеер при сворачивании",
                    hint = "Во время игры приложение уходит в «картинку в картинке»",
                    checked = Prefs.pipAutoEnter,
                    onChange = Prefs::changePipAutoEnter,
                )
            }
            PreviewCard()
        }
    }

    if (picking) {
        AccentPickerDialog(
            initial = AccentState.rgb,
            onDismiss = { picking = false },
            onDone = {
                AccentState.selectCustom(it)
                picking = false
            },
        )
    }
}

/** Образец спектра с текущим акцентом под переключателем визуализатора. */
@Composable
private fun SpectrumPreview() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .island(Pl.surface1, Radius.control),
    ) {
        SpectrumBars(
            color = Pl.accent.copy(alpha = 0.7f),
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(start = 12.dp, end = 12.dp, top = 10.dp),
            barWidth = 4.dp,
            gap = 3.dp,
            idleDemo = true,
        )
    }
}

/** Карточек темы в ряду. */
private const val THEME_COLUMNS = 3

/** Подпись сегмента режима: «Как в системе» в треть узкой карточки не помещается. */
private fun modeLabel(mode: ThemeMode): String = if (mode == ThemeMode.System) "Система" else mode.title

/** Подпись выбранной темы: «Полночь, светлая»; в режиме системы с пометкой «(по системе)». */
private fun themeSummary(family: Family, mode: ThemeMode, tone: Tone): String {
    val toneTitle = if (tone == Tone.Dark) "тёмная" else "светлая"
    val suffix = if (mode == ThemeMode.System) " (по системе)" else ""
    return "${family.title}, $toneTitle$suffix"
}

/**
 * Карточка темы: миниатюра в текущем тоне и название под ней. Выбранная — кольцо акцентом
 * 2 dp с зазором 2 dp.
 */
@Composable
private fun ThemeCard(family: Family, tone: Tone, modifier: Modifier = Modifier) {
    val selected = ThemeState.family == family
    Column(
        modifier
            .clip(RoundedCornerShape(Radius.card))
            .selectable(selected = selected, role = Role.RadioButton, onClick = { ThemeState.selectFamily(family) }),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Место под кольцо есть всегда: при выборе ничего не сдвигается.
        val ring = if (selected) {
            Modifier.border(2.dp, Pl.accent, RoundedCornerShape(Radius.card))
        } else {
            Modifier
        }
        Box(ring.padding(4.dp)) { ThemePreview(family.colors(tone)) }
        Spacer(Modifier.height(2.dp))
        PlText(
            family.title,
            if (selected) PlType.captionStrong else PlType.caption,
            if (selected) Pl.text else Pl.text2,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

private fun paletteColor(rgb: Int) = Color(0xFF000000.toInt() or (rgb and 0xFFFFFF))

/**
 * Миниатюра окна в палитре [colors]: база, остров страницы с полосками текста, остров плеера с
 * дорожкой акцентом и точки меню на базе. Цвета берутся из палитры, а не из текущей темы окна.
 */
@Composable
private fun ThemePreview(colors: PlColors) {
    val accent = paletteColor(AccentShades.of(AccentState.rgb, colors).mark)
    val strong = paletteColor(colors.textPrimary)
    val soft = paletteColor(colors.textTertiary)
    val island = paletteColor(colors.surface1)
    Column(
        Modifier
            .fillMaxWidth()
            .aspectRatio(0.72f)
            .island(paletteColor(colors.bg), Radius.tile)
            .padding(start = 3.dp, end = 3.dp, top = 3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .island(island, 6.dp)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.fillMaxWidth(0.55f).height(6.dp).background(strong, CircleShape))
            for (width in listOf(0.9f, 0.7f, 0.8f)) {
                Box(Modifier.fillMaxWidth(width).height(4.dp).background(soft, CircleShape))
            }
        }
        Box(
            Modifier.fillMaxWidth().height(14.dp).island(island, 5.dp).padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxWidth().height(2.dp).background(strong.copy(alpha = 0.14f), CircleShape))
            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(0.55f).height(2.dp).background(accent, CircleShape))
        }
        Row(
            Modifier.fillMaxWidth().height(11.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (index in 0 until 4) {
                Box(Modifier.size(4.dp).background(if (index == 0) accent else soft, CircleShape))
            }
        }
    }
}

/**
 * Кружок акцента 32 dp в зоне 44 dp: исходный цвет (не затемнённый под светлый тон), у
 * выбранного кольцо цвета текста с зазором 3 dp.
 */
@Composable
private fun Swatch(fill: Color, description: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(42.dp).border(2.dp, Pl.text, CircleShape))
        Box(Modifier.size(32.dp).background(fill, CircleShape))
    }
}

/**
 * Последний кружок: пунктирный «+», пока свой цвет не выбран; потом закрашен
 * своим цветом и выбран. Нажатие всегда открывает выбор цвета.
 */
@Composable
private fun CustomSwatch(onClick: () -> Unit) {
    val custom = AccentState.custom
    if (custom != null) {
        Swatch(fill = AccentState.color, description = "Свой цвет", selected = true, onClick = onClick)
        return
    }
    val dash = Pl.outline
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Свой цвет" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(32.dp)) {
            val stroke = 1.dp.toPx()
            drawCircle(
                color = dash,
                radius = (size.minDimension - stroke) / 2f,
                style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
            )
        }
        PlIcon(R.drawable.ic_plus, 16.dp, Pl.text2)
    }
}

/** Образец: строка трека «играет» с дорожкой и две кнопки с текущим акцентом. */
@Composable
private fun PreviewCard() {
    SettingCard {
        SettingHead("Предпросмотр")
        Spacer(Modifier.height(8.dp))
        // Строка сама отступает на ROW_MARGIN, как в списке.
        Box(Modifier.fillMaxWidth().height(64.dp)) {
            Row(
                Modifier.fillMaxSize().rowSurface(current = true).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(48.dp).island(Color.Black, Radius.cover).background(coverPlaceholder("preview")),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(48.dp).background(Color.Black.copy(alpha = 0.5f)))
                    EqBars(24.dp, Color.White, animated = false)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    PlText("Ночной трамвай", PlType.bodyMedium, Pl.accentText, maxLines = 1)
                    PlText("Северный Ветер", PlType.secondary, Pl.text2, maxLines = 1)
                }
                Spacer(Modifier.width(12.dp))
                PlIcon(R.drawable.ic_heart_filled, 22.dp, Pl.accent)
                Spacer(Modifier.width(12.dp))
                PlIcon(R.drawable.ic_more, 20.dp, Pl.text3)
            }
            ThinRail(
                { 0.4f },
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = ROW_MARGIN + 70.dp, end = ROW_MARGIN + 10.dp, bottom = 3.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlButton("Слушать", Modifier.weight(1f), height = 44.dp, icon = R.drawable.ic_play_filled)
            PlButton(
                "Перемешать",
                Modifier.weight(1f),
                kind = ButtonKind.OnCard,
                height = 44.dp,
                icon = R.drawable.ic_shuffle,
            )
        }
    }
}
