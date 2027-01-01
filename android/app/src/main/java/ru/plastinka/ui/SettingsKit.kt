package ru.plastinka.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

// Общие элементы экранов настроек: на них опираются все подэкраны.

/** Поля карточки настройки. */
private val CARD_PAD_X = 16.dp
private val CARD_PAD_Y = 14.dp

/** Отступ зависимой настройки внутри карточки. */
private val SUB_LEFT = 12.dp

/** Колонка карточек настроек с зазором 8 dp. */
@Composable
fun SettingCards(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = PAGE_INSET),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** Подложка карточки без внутренних полей: их ставят строки, чтобы нажатие было во всю ширину. */
@Composable
fun CardSurface(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().island(Pl.surface2, Radius.card), content = content)
}

/** Карточка одной настройки; кладётся в [SettingCards]. С [onClick] нажимается целиком. */
@Composable
fun SettingCard(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    CardSurface {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = CARD_PAD_X, vertical = CARD_PAD_Y),
            content = content,
        )
    }
}

/** Заголовок и пояснение карточки настройки. */
@Composable
fun SettingHead(title: String, hint: String? = null, style: TextStyle = PlType.bodyStrong) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        PlText(title, style)
        if (hint != null) PlText(hint, PlType.secondary, Pl.text2)
    }
}

/**
 * Настройка с переключателем: нажимается вся шапка. [details] — зависимые настройки в той же
 * карточке; без них шапка занимает карточку целиком.
 */
@Composable
fun ToggleCard(
    title: String,
    hint: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    @DrawableRes icon: Int? = null,
    details: (@Composable ColumnScope.() -> Unit)? = null,
) {
    CardSurface {
        ToggleLine(
            title,
            hint,
            checked,
            onChange,
            PlType.bodyStrong,
            Modifier.padding(horizontal = CARD_PAD_X, vertical = CARD_PAD_Y),
            icon,
        )
        if (details != null) {
            Column(
                Modifier.fillMaxWidth().padding(start = CARD_PAD_X, end = CARD_PAD_X, bottom = CARD_PAD_Y),
                verticalArrangement = Arrangement.spacedBy(CARD_PAD_Y),
                content = details,
            )
        }
    }
}

/** Зависимый переключатель внутри [ToggleCard]. */
@Composable
fun SubToggle(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ToggleLine(title, hint, checked, onChange, PlType.bodyMedium, Modifier.padding(start = SUB_LEFT))
}

/** Зависимое содержимое карточки, не переключатель: тот же отступ, что у [SubToggle]. */
@Composable
fun SubBlock(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(start = SUB_LEFT),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun ToggleLine(
    title: String,
    hint: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    style: TextStyle,
    padding: Modifier,
    @DrawableRes icon: Int? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .then(padding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            PlIcon(icon, 22.dp, Pl.text2)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) { SettingHead(title, hint, style) }
        Spacer(Modifier.width(14.dp))
        PlSwitch(checked)
    }
}

/** Заголовок раздела внутри подэкрана: 20 dp от предыдущей карточки и 8 dp до своей. */
@Composable
fun SectionTitle(text: String) {
    PlText(text, PlType.title, modifier = Modifier.padding(start = PAGE_INSET, end = PAGE_INSET, top = 20.dp, bottom = 8.dp))
}

/** Подэкран настроек: стрелка назад, крупный заголовок и прокручиваемое содержимое. */
@Composable
fun SettingsPageScaffold(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BackBar(onBack)
        PlText(title, PlType.display, modifier = Modifier.padding(horizontal = PAGE_INSET))
        Spacer(Modifier.height(14.dp))
        content()
        Spacer(Modifier.height(16.dp))
    }
}

/** Строка-переход: значок, заголовок, подпись и шеврон «вправо». */
@Composable
fun SettingsRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .rowSurface(current = false)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlIcon(icon, 22.dp, Pl.text2)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PlText(title, PlType.bodyMedium, maxLines = 1)
            PlText(subtitle, PlType.secondary, Pl.text2, maxLines = 1)
        }
        Chevron()
    }
}

/** Переключатель 44×26 с ручкой 20. Включён — заливка акцентом, выключен — surface4. */
@Composable
fun PlSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val track by animateColorAsState(if (checked) Pl.accentFill else Pl.surface4, tween(160), label = "switch-track")
    val idle = if (Pl.isLight) Color.White else Pl.text2
    val thumb by animateColorAsState(if (checked) Pl.onAccent else idle, tween(160), label = "switch-thumb")
    val offset = animateDpAsState(if (checked) 21.dp else 3.dp, glideSpring(), label = "switch-offset")
    Box(modifier.size(width = 44.dp, height = 26.dp).clip(CircleShape).background(track, CircleShape)) {
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToPx(), 3.dp.roundToPx()) }
                .size(20.dp)
                .background(thumb, CircleShape),
        )
    }
}

/** Строка выбора одного из вариантов внутри [CardSurface]: название, пояснение и «радио» справа. */
@Composable
fun ChoiceRow(
    title: String,
    hint: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = CARD_PAD_X, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) { SettingHead(title, hint, PlType.bodyMedium) }
        Spacer(Modifier.width(14.dp))
        Box(
            Modifier
                .size(20.dp)
                .border(2.dp, if (selected) Pl.accent else Pl.textDisabled, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(10.dp).background(Pl.accent, CircleShape))
        }
    }
}

/** Подпись ко всей странице: мелкий серый текст с полями как у заголовков. */
@Composable
fun SettingsNote(text: String) {
    PlText(text, PlType.caption, Pl.text3, Modifier.padding(horizontal = PAGE_INSET, vertical = 8.dp))
}
