package ru.plastinka.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import ru.plastinka.R
import ru.plastinka.data.EqNameError
import ru.plastinka.data.EqPresetId
import ru.plastinka.data.EqPresets
import ru.plastinka.data.Prefs

/**
 * «Эквалайзер»: переключатель, пресеты, десять полос, предусилитель. Каждое
 * изменение сразу уходит в звуковой тракт; на диск — по окончании жеста и при
 * выборе пресета. Состояние всегда берём из [Prefs.eq] в момент действия, а не из
 * снимка композиции: два быстрых касания не затрут друг друга.
 */
@Composable
fun EqualizerScreen(onBack: () -> Unit) {
    val state = Prefs.eq
    val dimmed = !state.settings.enabled
    var saving by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }

    SettingsPageScaffold("Эквалайзер", onBack) {
        SettingCards {
            ToggleCard(
                title = "Эквалайзер",
                hint = "Меняет звук на лету, на качество потока не влияет",
                checked = state.settings.enabled,
                onChange = { Prefs.changeEq(Prefs.eq.withEnabled(it), save = true) },
            )
            SettingCard {
                SettingHead("Пресет", state.presetTitle())
                Spacer(Modifier.height(12.dp))
                PresetChips(
                    selected = state.preset,
                    custom = state.custom.map { it.name },
                    onPick = { Prefs.changeEq(Prefs.eq.withPreset(it), save = true) },
                    onRemove = { removing = it },
                    onSave = { saving = true },
                )
            }
            // Без боковых полей: десяти ползункам нужна вся ширина карточки.
            CardSurface {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
                    SettingHead(
                        "Полосы",
                        "От −12 до +12 дБ, шаг 0,5 дБ. Двигайте полосы пальцем: звук меняется сразу.",
                    )
                }
                EqBands(
                    gains = state.settings.gains,
                    dimmed = dimmed,
                    onBand = { index, tenths -> Prefs.changeEq(Prefs.eq.withBand(index, tenths), save = false) },
                    onCommit = Prefs::saveEq,
                )
                Spacer(Modifier.height(12.dp))
            }
            SettingCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlText("Предусилитель", PlType.bodyStrong, modifier = Modifier.weight(1f))
                    PlText(formatEqDb(state.settings.preamp), PlType.secondaryStrong, if (dimmed) Pl.text3 else Pl.text)
                }
                PlText(
                    if (state.settings.autoPreamp) {
                        "Общий уровень до полос. С учётом автоматического: ${formatEqDb(state.settings.effectivePreamp())}"
                    } else {
                        "Общий уровень до полос"
                    },
                    PlType.secondary,
                    Pl.text2,
                )
                EqPreampSlider(
                    tenths = state.settings.preamp,
                    dimmed = dimmed,
                    onChange = { Prefs.changeEq(Prefs.eq.withPreamp(it), save = false) },
                    onCommit = Prefs::saveEq,
                )
            }
            ToggleCard(
                title = "Автоматический предусилитель",
                hint = "Снижает общий уровень на величину наибольшего усиления, чтобы звук не искажался",
                checked = state.settings.autoPreamp,
                onChange = { Prefs.changeEq(Prefs.eq.withAutoPreamp(it), save = true) },
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = PAGE_INSET), horizontalArrangement = Arrangement.End) {
            PlButton(
                "Сбросить",
                kind = ButtonKind.Secondary,
                height = 44.dp,
                enabled = !state.isFlat(),
                onClick = { Prefs.changeEq(Prefs.eq.reset(), save = true) },
            )
        }
    }

    if (saving) SavePresetDialog(onDismiss = { saving = false })
    removing?.let { name ->
        PlDialog(
            title = "Удалить пресет «$name»?",
            onDismiss = { removing = null },
            confirm = "Удалить",
            confirmKind = ButtonKind.Danger,
            onConfirm = {
                removing = null
                Prefs.changeEq(Prefs.eq.withoutCustom(name), save = true)
            },
        )
    }
}

/** «Таблетки» пресетов с переносом строк: встроенные, свои (с крестиком) и «Сохранить как…». */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetChips(
    selected: EqPresetId?,
    custom: List<String>,
    onPick: (EqPresetId) -> Unit,
    onRemove: (String) -> Unit,
    onSave: () -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (preset in EqPresets) {
            val id = EqPresetId.Builtin(preset.key)
            Choice(preset.title, selected == id, onClick = { onPick(id) })
        }
        for (name in custom) {
            val id = EqPresetId.Custom(name)
            CustomPreset(name, selected == id, onClick = { onPick(id) }, onRemove = { onRemove(name) })
        }
        Choice("Сохранить как…", selected = false, onClick = onSave, icon = R.drawable.ic_plus)
    }
}

/** Свой пресет: та же таблетка, что [Choice], с крестиком «удалить» справа. */
@Composable
private fun CustomPreset(title: String, selected: Boolean, onClick: () -> Unit, onRemove: () -> Unit) {
    val content = if (selected) Pl.onAccent else Pl.text
    Row(
        Modifier
            .height(36.dp)
            .island(if (selected) Pl.accentFill else Pl.surface3, Radius.control),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .height(36.dp)
                .selectable(selected = selected, onClick = onClick)
                .padding(start = 12.dp, end = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            PlText(title, PlType.secondaryMedium, content, maxLines = 1)
        }
        Box(
            Modifier
                .size(36.dp)
                .clickable(onClick = onRemove)
                .semantics { contentDescription = "Удалить пресет «$title»" },
            contentAlignment = Alignment.Center,
        ) {
            PlIcon(R.drawable.ic_close, 14.dp, content)
        }
    }
}

/** «Сохранить как…»: имя своего пресета. Ошибка имени показывается в диалоге, поле остаётся открытым. */
@Composable
private fun SavePresetDialog(onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<EqNameError?>(null) }
    val save = {
        val problem = Prefs.eq.nameError(name)
        if (problem == null) {
            Prefs.changeEq(Prefs.eq.savedAs(name), save = true)
            onDismiss()
        } else {
            error = problem
        }
    }
    PlDialog(
        title = "Новый пресет",
        onDismiss = onDismiss,
        text = "Сохранятся текущие полосы и предусилитель",
        confirm = "Сохранить",
        onConfirm = { save() },
    ) {
        PlField(
            value = name,
            onValueChange = {
                name = it
                error = null
            },
            placeholder = "Название пресета",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
        error?.let { PlText(it.text, PlType.caption, Pl.error) }
    }
}
