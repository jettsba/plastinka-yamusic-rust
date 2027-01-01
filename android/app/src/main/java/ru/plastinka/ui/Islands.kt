package ru.plastinka.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Окно «Дорожки»: на базе `bg` лежат ровные острова `surface1`.

/** Зазор между островами и до края экрана. */
val ISLAND_GAP = 8.dp

/** Поле содержимого внутри острова. */
val PAGE_INSET = 14.dp

/** Поле строки списка снаружи: подсветка не доходит до края острова; ещё 10 dp — внутри строки. */
val ROW_MARGIN = 4.dp

/** Скругления. У кнопки радиус — четверть высоты. */
object Radius {
    /** Обложка в строке. */
    val cover = 6.dp

    /** Обложка-плитка. */
    val tile = 8.dp

    /** Кнопка 40, поле, пункт меню, подсветка строки. */
    val control = 10.dp

    /** Карточка на странице. */
    val card = 12.dp

    /** Большая обложка. */
    val bigCover = 14.dp

    /** Остров, диалог, шторка. */
    val island = 16.dp
}

/** Остров: содержимое обрезается его краями и лежит на ровной заливке [color]. */
fun Modifier.island(color: Color, radius: Dp = Radius.island): Modifier =
    clip(RoundedCornerShape(radius)).background(color)

/**
 * Строка списка: поля [ROW_MARGIN], скругление и подсветка играющей ([current]), одинаковая
 * на странице и в шторке. Следом строка ставит `clickable` и внутренние поля 10 dp.
 */
@Composable
fun Modifier.rowSurface(current: Boolean): Modifier {
    val fill = if (current) Pl.tint(0.07f) else Color.Transparent
    return padding(horizontal = ROW_MARGIN).clip(RoundedCornerShape(Radius.control)).background(fill)
}
