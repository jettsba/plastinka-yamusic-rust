package ru.plastinka.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

// Шторки и диалоги — отдельные карточки цвета `popover`.

/** Ручка шторки: 36×4. */
@Composable
internal fun SheetHandle() {
    Box(
        Modifier
            .padding(top = 10.dp, bottom = 16.dp)
            .size(width = 36.dp, height = 4.dp)
            .background(Pl.tint(0.2f), RoundedCornerShape(2.dp)),
    )
}

/**
 * Нижняя шторка: карточка с зазором от краёв экрана, а не лист от края. Сам лист прозрачный и
 * без отступов; полосу навигации учитывает внешняя колонка, поэтому `navigationBarsPadding`
 * внутри содержимого ничего не добавляет.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlBottomSheet(
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.island)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RectangleShape,
        containerColor = Color.Transparent,
        contentColor = Pl.text,
        scrimColor = Pl.scrim,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = ISLAND_GAP, end = ISLAND_GAP, bottom = ISLAND_GAP)
                .clip(shape)
                .background(Pl.popover)
                .border(1.dp, Pl.border, shape),
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { SheetHandle() }
            content()
        }
    }
}

/**
 * Диалог: заголовок, необязательные текст и [content], внизу две равные кнопки: слева
 * [dismiss] (`null` — без неё), справа главная [confirm].
 */
@Composable
internal fun PlDialog(
    title: String,
    onDismiss: () -> Unit,
    confirm: String,
    onConfirm: () -> Unit,
    text: String? = null,
    confirmKind: ButtonKind = ButtonKind.Primary,
    confirmEnabled: Boolean = true,
    dismiss: String? = "Отмена",
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(Radius.island)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(Pl.popover)
                .border(1.dp, Pl.border, shape)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Длинное содержимое прокручивается, кнопки остаются на месте.
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PlText(title, PlType.title)
                if (text != null) PlText(text, PlType.secondary, Pl.text2)
                content?.invoke(this)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (dismiss != null) {
                    PlButton(
                        dismiss,
                        Modifier.weight(1f),
                        kind = ButtonKind.OnCard,
                        height = 44.dp,
                        onClick = onDismiss,
                    )
                }
                PlButton(
                    confirm,
                    Modifier.weight(1f),
                    kind = confirmKind,
                    height = 44.dp,
                    enabled = confirmEnabled,
                    onClick = onConfirm,
                )
            }
        }
    }
}
