package ru.plastinka.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import ru.plastinka.R

/** Открыть ссылку во внешнем браузере; если открыть нечем — тихо ничего не делаем. */
fun openUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Exception) {
        // Нет браузера или ссылка не открылась: приложение это не роняет.
    }
}

/** Текст со стилем и цветом из шкалы макета. */
@Composable
fun PlText(
    text: String,
    style: TextStyle,
    color: Color = Pl.text,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        text = text,
        style = style,
        color = color,
        modifier = modifier,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
    )
}

/** Иконка Lucide из `res/drawable/ic_*.xml`: белая, красится через tint. */
@Composable
fun PlIcon(
    @DrawableRes id: Int,
    size: Dp = 24.dp,
    tint: Color = Pl.text,
    modifier: Modifier = Modifier,
) {
    Icon(painterResource(id), contentDescription = null, modifier = modifier.size(size), tint = tint)
}

enum class ButtonKind { Primary, Secondary, OnCard, Danger, Ghost }

/** Заливка кнопки без акцента и поля ввода в покое. */
private const val SECONDARY_TINT = 0.07f

/**
 * Кнопка с подписью; радиус — четверть высоты. Высота 48/52 — обычная, 36–44 — малая.
 * [ButtonKind.OnCard] — та же [ButtonKind.Secondary] на карточке, чтобы не сливаться с ней.
 * `onClick == null` — некликабельная (предпросмотр).
 */
@Composable
fun PlButton(
    label: String,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    height: Dp = 48.dp,
    @DrawableRes icon: Int? = null,
    fillWidth: Boolean = false,
    enabled: Boolean = true,
    ghostColor: Color = Pl.text2,
    onClick: (() -> Unit)? = null,
) {
    val big = height >= 48.dp
    val (fill, textColor) = when (kind) {
        ButtonKind.Primary -> Pl.accentFill to Pl.onAccent
        ButtonKind.Secondary -> Pl.tint(SECONDARY_TINT) to Pl.text
        ButtonKind.OnCard -> Pl.tint(0.12f) to Pl.text
        ButtonKind.Danger -> Pl.errorSoft to Pl.error
        ButtonKind.Ghost -> Color.Transparent to ghostColor
    }
    val shown = if (enabled || kind == ButtonKind.Ghost) fill else Pl.tint(0.05f)
    val color = if (enabled) textColor else Pl.textDisabled
    val small = height <= 40.dp
    var m = modifier
    if (fillWidth) m = m.fillMaxWidth()
    m = m.height(height).clip(RoundedCornerShape(height / 4)).background(shown)
    if (onClick != null) m = m.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    Row(
        m.padding(
            start = if (small) 12.dp else if (icon != null) 14.dp else 16.dp,
            end = if (small) 12.dp else 16.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) PlIcon(icon, if (big) 18.dp else 16.dp, color)
        PlText(label, if (big) PlType.bodyStrong else PlType.secondaryStrong, color, maxLines = 1)
    }
}

/** Кнопка-значок с заливкой [ButtonKind.Secondary] и радиусом в четверть: шапки страниц. */
@Composable
fun SquareButton(
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    tint: Color = Pl.text,
    description: String? = null,
) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size / 4))
            .background(Pl.tint(SECONDARY_TINT))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (description != null) contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        PlIcon(icon, 20.dp, tint)
    }
}

/** Таблетка выбора (настройки волны, пресеты эквалайзера): выбранная залита акцентом. */
@Composable
fun Choice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
) {
    val content = if (selected) Pl.onAccent else Pl.text
    Row(
        modifier
            .height(36.dp)
            .clip(RoundedCornerShape(Radius.control))
            .background(if (selected) Pl.accentFill else Pl.surface3)
            .selectable(selected = selected, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) PlIcon(icon, 16.dp, content)
        PlText(label, PlType.secondaryMedium, content, maxLines = 1)
    }
}

/** Пружина подсветки меню и переключателей. */
fun <T> glideSpring() = spring<T>(dampingRatio = 0.8f, stiffness = 260f)

/**
 * Куда прокрутить ряд, чтобы отрезок [from]…[to] был виден целиком; `null` — он и так виден.
 * [value] — текущая прокрутка, [view] — ширина видимой части, px.
 */
internal fun scrollToShow(value: Int, view: Int, from: Float, to: Float): Int? = when {
    from < value -> from.roundToInt().coerceAtLeast(0)
    to > value + view -> (to - view).roundToInt()
    else -> null
}.takeIf { it != value }

/**
 * Переключатель из нескольких вариантов: подсветка выбранного переезжает пружиной, первый
 * показ без движения. [plate] — с подложкой (в карточке настроек), без неё — вкладки
 * страницы. [fill] — пункты равной ширины на всю строку, иначе ряд прокручивается вбок,
 * когда не помещается.
 */
@Composable
fun Segmented(
    items: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    plate: Boolean = false,
    fill: Boolean = false,
    /** Поле по бокам внутри прокрутки: длинный ряд уходит под край острова, а не обрезается перед ним. */
    inset: Dp = 0.dp,
) {
    val light = Pl.isLight
    val glow = when {
        !light -> Pl.surface4
        plate -> Pl.surface1
        else -> Pl.surface3
    }
    val base = if (light) Pl.surface3 else Pl.surface1
    // Для каждого пункта: x — левый край, y — ширина, px.
    val places = remember(items) { mutableStateMapOf<Int, Offset>() }
    val left = remember(items) { Animatable(0f) }
    val width = remember(items) { Animatable(0f) }
    // Номер пункта, под которым подсветка уже стоит; -1 — ещё нигде.
    var placedAt by remember(items) { mutableIntStateOf(-1) }
    val target = places[selected]
    LaunchedEffect(items, selected, target) {
        if (target == null) return@LaunchedEffect
        if (placedAt < 0 || placedAt == selected) {
            // Первый показ или сменилась только раскладка: без движения.
            left.snapTo(target.x)
            width.snapTo(target.y)
            placedAt = selected
        } else {
            // Сразу, а не после анимации: вернулись к прежнему пункту на полпути — тоже едем, а не прыгаем.
            placedAt = selected
            launch { left.animateTo(target.x, glideSpring()) }
            width.animateTo(target.y, glideSpring())
        }
    }
    val itemRadius = 8.dp
    var outer = modifier
    if (fill) outer = outer.fillMaxWidth()
    if (plate) outer = outer.clip(RoundedCornerShape(Radius.control)).background(base).padding(3.dp)
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val edge = with(density) { maxOf(inset, 16.dp).toPx() }
    LaunchedEffect(selected, target, scroll.maxValue) {
        // Выбранный пункт за краем длинного ряда подвозим целиком, с полем до края.
        if (fill || target == null || scroll.maxValue == 0) return@LaunchedEffect
        val start = with(density) { inset.toPx() } + target.x
        scrollToShow(scroll.value, scroll.viewportSize, start - edge, start + target.y + edge)
            ?.let { scroll.animateScrollTo(it) }
    }
    var row: Modifier =
        if (fill) Modifier.fillMaxWidth() else Modifier.horizontalScroll(scroll).padding(horizontal = inset)
    row = row.selectableGroup().drawBehind {
        val own = places[selected] ?: return@drawBehind
        // До первого размещения анимации ещё не на месте: рисуем сразу под выбранным.
        val first = placedAt < 0
        drawRoundRect(
            glow,
            topLeft = Offset(if (first) own.x else left.value, 0f),
            size = Size(if (first) own.y else width.value, size.height),
            cornerRadius = CornerRadius(itemRadius.toPx()),
        )
    }
    Box(outer) {
        Row(row) {
            items.forEachIndexed { index, label ->
                Box(
                    Modifier
                        .then(if (fill) Modifier.weight(1f) else Modifier)
                        .onPlaced { places[index] = Offset(it.positionInParent().x, it.size.width.toFloat()) }
                        .height(34.dp)
                        .clip(RoundedCornerShape(itemRadius))
                        .selectable(selected = index == selected, role = Role.Tab) { onSelect(index) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    PlText(
                        label,
                        PlType.secondaryStrong,
                        if (index == selected) Pl.text else Pl.text2,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * Чип: 36 dp, выбранный — заливка text и тёмный текст. `fill` — полупрозрачная
 * заливка вместо рамки (чипы на цветном фоне, макет 04); `icon` — значок 16 dp
 * слева (поле слева 12); `trailingIcon` — значок 16 dp справа (подпись при нехватке
 * места обрезается, значок остаётся); `color` — цвет текста и значка невыбранного чипа.
 * `compact` — мелкая подпись и узкие поля: для ряда равных чипов (переключатель режима темы).
 * Подпись по центру, если чип шире содержимого.
 */
@Composable
fun Chip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    @DrawableRes trailingIcon: Int? = null,
    fill: Color? = null,
    color: Color = Pl.text,
    compact: Boolean = false,
) {
    val shape = CircleShape
    var m = modifier.height(36.dp).clip(shape)
    m = when {
        selected -> m.background(Pl.text, shape)
        fill != null -> m.background(fill, shape)
        else -> m.border(1.dp, Pl.outline, shape)
    }
    // Выбранный чип залит цветом текста, поэтому значок и подпись — цветом фона.
    val content = if (selected) Pl.bg else color
    Row(
        m.clickable(onClick = onClick).padding(
            start = if (compact) 6.dp else if (icon != null) 12.dp else 14.dp,
            end = if (compact) 6.dp else 14.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) PlIcon(icon, 16.dp, content)
        PlText(
            label,
            if (compact) PlType.captionStrong else PlType.secondaryStrong,
            content,
            modifier = if (trailingIcon != null) Modifier.weight(1f, fill = false) else Modifier,
            maxLines = 1,
        )
        if (trailingIcon != null) PlIcon(trailingIcon, 16.dp, content)
    }
}

/** Значок Play/Pause: один переходит в другой за 180 мс (растёт и проявляется). */
@Composable
fun PlayGlyph(playing: Boolean, size: Dp, color: Color, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = playing,
        modifier = modifier.size(size),
        transitionSpec = {
            (scaleIn(tween(180), initialScale = 0.6f) + fadeIn(tween(180))) togetherWith
                (scaleOut(tween(180), targetScale = 0.6f) + fadeOut(tween(180)))
        },
        label = "play-glyph",
    ) { shown ->
        PlIcon(if (shown) R.drawable.ic_pause_filled else R.drawable.ic_play_filled, size, color)
    }
}

/**
 * Круглая кнопка Play/Pause; иконка — 42 % размера. `loading` — звук ждёт сеть: по краю
 * кнопки крутится тонкий ободок, значок остаётся (как спиннер на десктопе).
 */
@Composable
fun PlayButton(
    size: Dp,
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Pl.accentFill,
    onColor: Color = Pl.onAccent,
    loading: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val shown by rememberPressedColor(color, source)
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) 0.94f else 1f, tween(120), label = "press-scale")
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(CircleShape)
            .background(shown, CircleShape)
            .clickable(interactionSource = source, indication = LocalIndication.current, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        PlayGlyph(playing, size * 0.42f, onColor)
        if (loading) {
            CircularProgressIndicator(
                Modifier.size(size - 6.dp),
                color = onColor.copy(alpha = 0.85f),
                strokeWidth = 2.dp,
            )
        }
    }
}

/**
 * Цвет круглой кнопки с откликом нажатия за 120 мс: заливка акцентом переходит в
 * `accentPressed`, любой другой цвет темнеет на 16 %.
 */
@Composable
fun rememberPressedColor(
    base: Color,
    source: InteractionSource,
): State<Color> {
    val pressed by source.collectIsPressedAsState()
    val down = if (base == Pl.accentFill) Pl.accentPressed else lerp(base, Color.Black, 0.16f)
    return animateColorAsState(if (pressed) down else base, tween(120), label = "pressed")
}

/** Запрос картинки обложки с плавной сменой [fadeMs] мс; 0 — обычная ссылка. */
@Composable
internal fun fadingCover(url: String, fadeMs: Int): Any {
    if (fadeMs <= 0) return url
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(url, fadeMs) {
        coil.request.ImageRequest.Builder(context).data(url).crossfade(fadeMs).build()
    }
}

/**
 * Появление экрана (десктоп: `PAGE` 200 мс, `EaseOutCubic`): при смене [key] новый экран проступает
 * из фона и поднимается на 12 dp снизу, старый исчезает сразу, без перекрёстного затухания.
 * Первый показ без движения. Отдаёт модификатор, а не обёртку: у вкладок проступает только
 * содержимое острова, сам остров не мигает. Движение идёт в фазе отрисовки (`graphicsLayer`),
 * без перекомпозиции каждый кадр.
 */
@Composable
fun rememberPageAppear(key: Any?): Modifier {
    val first = remember { booleanArrayOf(true) }
    // Новый ключ — новый аниматор, уже на 0: кадра с готовым экраном до начала движения нет.
    val progress = remember(key) {
        androidx.compose.animation.core.Animatable(if (first[0]) 1f else 0f).also { first[0] = false }
    }
    LaunchedEffect(progress) {
        if (progress.value < 1f) {
            progress.animateTo(1f, androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.EaseOutCubic))
        }
    }
    val lift = with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.toPx() }
    return Modifier.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * lift
    }
}

/** Экран с появлением [rememberPageAppear]; содержимое не пересоздаётся: состояние и загрузки сохраняются. */
@Composable
fun PageAppear(key: Any?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize().then(rememberPageAppear(key))) { content() }
}

/** Аккаунт для аватара: адрес картинки (может не быть) и буква-запас. */
data class AvatarInfo(val url: String?, val letter: String)

/** Аватар аккаунта; вне основного интерфейса (вход, подписка) — без картинки и буквы. */
val LocalAvatar = androidx.compose.runtime.staticCompositionLocalOf { AvatarInfo(null, "") }

/**
 * Аватар: ровная заливка, под ним буква имени (или иконка без имени), поверх —
 * картинка Яндекс ID. Нет картинки или сбой загрузки — остаётся буква.
 * Картинка только в памяти: дисковый кэш Coil выключен.
 */
@Composable
fun Avatar(size: Dp, modifier: Modifier = Modifier) {
    val info = LocalAvatar.current
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Pl.tint(0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        if (info.letter.isEmpty()) {
            PlIcon(R.drawable.ic_user, size * 0.5f, Pl.text)
        } else {
            PlText(info.letter, PlType.bodyStrong)
        }
        val url = info.url
        if (url != null) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val request = androidx.compose.runtime.remember(url) {
                coil.request.ImageRequest.Builder(context)
                    .data(url)
                    .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier = Modifier.size(size),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        }
    }
}

/**
 * Логотип-пластинка (десктоп: `logo`): чёрный диск в любой теме, две дорожки, наклейка
 * акцентом и отверстие. Обводка края нужна только на тёмном фоне.
 */
@Composable
fun Vinyl(size: Dp, modifier: Modifier = Modifier) {
    val accent = Pl.accent
    val hole = Pl.bg
    val edgeColor = if (Pl.isLight) null else Pl.surface4
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val center = Offset(s / 2, s / 2)
        val line = 1.dp.toPx()
        // Доли диаметра от 28, как на десктопе; обводка — внутри круга.
        fun ring(color: Color, part: Float) =
            drawCircle(color, radius = (s * part / 28f - line) / 2, center = center, style = Stroke(line))
        drawCircle(Color(0xFF08090B), radius = s / 2, center = center)
        if (edgeColor != null) ring(edgeColor, 28f)
        val groove = Color.White.copy(alpha = 0.1f)
        ring(groove, 22f)
        ring(groove, 17f)
        drawCircle(accent, radius = s * 11f / 56f, center = center)
        drawCircle(hole, radius = maxOf(s * 3f / 56f, line), center = center)
    }
}

/** Во сколько раз слабее свечение в светлом тоне: 0,2 / 0,35. */
private const val LIGHT_GLOW_FACTOR = 0.2f / 0.35f

/** Мягкое свечение: радиальный градиент от акцента к прозрачному (без blur, он только с API 31). */
@Composable
fun Glow(size: Dp, modifier: Modifier = Modifier, color: Color = Pl.accent, alpha: Float = 0.5f) {
    // Светлый тон: свечение слабее (как подложка волны на десктопе, 0,2 против 0,35).
    val strength = if (Pl.isLight) alpha * LIGHT_GLOW_FACTOR else alpha
    Box(
        modifier
            .size(size)
            .background(
                Brush.radialGradient(
                    listOf(color.copy(alpha = strength), Color.Transparent),
                ),
            ),
    )
}

/** Пары цветов заглушек обложек, как в `src/ui/theme.rs`. */
private val COVER_GRADIENTS = listOf(
    0xFF5B4BDB to 0xFFC15BD8, 0xFF1F8A70 to 0xFF9AD94B, 0xFFE2574C to 0xFFF2A541,
    0xFF2A3B8F to 0xFF4FB3E8, 0xFF8E2D5A to 0xFFF06C9B, 0xFF3C3C46 to 0xFF8C8C99,
    0xFF0E7C86 to 0xFF57E0C6, 0xFFB5651D to 0xFFF4D35E, 0xFF6A1B9A to 0xFFF48FB1,
    0xFF263238 to 0xFF4DB6AC, 0xFFC62828 to 0xFF6A1B9A, 0xFF1565C0 to 0xFF00ACC1,
)

/** Градиент-заглушка: одна и та же для одного id, из левого верхнего угла в правый нижний. */
fun coverPlaceholder(seed: String): Brush {
    // Беззнаковые 64 бита с переполнением, как `usize` на десктопе: один и тот
    // же id даёт одну и ту же пару цветов в обоих клиентах.
    var sum = 0UL
    for (byte in seed.toByteArray(Charsets.UTF_8)) {
        sum = sum * 31UL + (byte.toInt() and 0xFF).toULong()
    }
    val index = (sum % COVER_GRADIENTS.size.toULong()).toInt()
    val pair = COVER_GRADIENTS.getOrElse(index) { 0xFF3C3C46 to 0xFF8C8C99 }
    return Brush.linearGradient(
        listOf(Color(pair.first), Color(pair.second)),
        start = Offset.Zero,
        end = Offset.Infinite,
    )
}

/** Обложка: картинка по ссылке поверх градиента-заглушки. */
@Composable
fun Cover(
    url: String?,
    seed: String,
    size: Dp,
    radius: Dp,
    modifier: Modifier = Modifier,
    /** Длительность плавной смены картинки, мс (`COVER` 260 мс на десктопе); 0 — без перехода. */
    fadeMs: Int = 0,
) {
    val shape = RoundedCornerShape(radius)
    Box(modifier.size(size).clip(shape).background(coverPlaceholder(seed), shape)) {
        if (url != null) {
            AsyncImage(
                model = fadingCover(url, fadeMs),
                contentDescription = null,
                modifier = Modifier.size(size),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        }
    }
}

/**
 * Верхняя панель подэкрана: стрелка назад (значок 24 dp на расстоянии 16 dp от
 * края, зона нажатия 44 dp). Высота 52 dp; у экранов с шапкой-обложкой — 56 dp.
 */
@Composable
fun BackBar(onBack: () -> Unit, height: Dp = 52.dp) {
    Box(
        Modifier.fillMaxWidth().height(height).padding(start = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(11.dp)).clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            PlIcon(R.drawable.ic_back, 24.dp, Pl.text)
        }
    }
}

/** Шеврон «дальше» из макета: 16×16, контур (6,3)-(11,8)-(6,13), линия 1,6, скруглённые концы. */
@Composable
fun Chevron(modifier: Modifier = Modifier, color: Color = Pl.text3) {
    Canvas(modifier.size(16.dp)) {
        val k = size.width / 16f
        val path = Path().apply {
            moveTo(6f * k, 3f * k)
            lineTo(11f * k, 8f * k)
            lineTo(6f * k, 13f * k)
        }
        drawPath(path, color, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Строка списка: обложка 48 (квадрат или круг), название и необязательная подпись. */
@Composable
fun MediaRow(
    coverUrl: String?,
    seed: String,
    /** Радиус обложки от 24 dp — круг, меньше — квадрат со скруглением строки. */
    radius: Dp,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    /** Кнопка справа (Play у карточки); `null` — без неё. */
    trailing: (@Composable () -> Unit)? = null,
    /** Строка играет сейчас. */
    current: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .rowSurface(current)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(coverUrl, seed, 48.dp, if (radius >= 24.dp) radius else Radius.cover)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PlText(title, PlType.bodyMedium, maxLines = 1)
            if (subtitle != null) PlText(subtitle, PlType.secondary, Pl.text2, maxLines = 1)
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/**
 * Плитка: квадратная обложка с радиусом 8 на всю ширину `modifier`, под ней
 * название (`secondaryStrong`) и подпись (`caption`, по умолчанию в одну строку).
 */
@Composable
fun MediaTile(
    coverUrl: String?,
    seed: String,
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    subtitleLines: Int = 1,
    /** Содержимое поверх обложки (Play в правом нижнем углу); `null` — без него. */
    overlay: (@Composable BoxScope.() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Radius.tile)
    // Зона нажатия скруглена только сверху: скругление снизу срезало бы начало подписи.
    val touchShape = RoundedCornerShape(topStart = Radius.tile, topEnd = Radius.tile)
    Column(modifier.clip(touchShape).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(coverPlaceholder(seed), shape)) {
            if (coverUrl != null) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            }
            overlay?.invoke(this)
        }
        Spacer(Modifier.height(6.dp))
        PlText(title, PlType.secondaryStrong, maxLines = 1)
        if (!subtitle.isNullOrEmpty()) PlText(subtitle, PlType.caption, Pl.text2, maxLines = subtitleLines)
    }
}

/** Тихая ссылка («Все треки»). */
@Composable
fun MoreLink(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PlText(
        label,
        PlType.secondaryStrong,
        Pl.text2,
        modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        maxLines = 1,
    )
}

/** Заголовок раздела страницы и, если есть, ссылка [more] справа. */
@Composable
fun SectionHeader(
    title: String,
    more: String? = null,
    modifier: Modifier = Modifier,
    onMore: () -> Unit = {},
) {
    Row(
        // Справа поле меньше на собственное поле ссылки: её подпись встаёт на общий край.
        modifier.fillMaxWidth().height(40.dp).padding(start = PAGE_INSET, end = PAGE_INSET - 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlText(title, PlType.title, modifier = Modifier.weight(1f), maxLines = 1)
        if (more != null) MoreLink(more, onMore)
    }
}

/** Крупный заголовок страницы-списка. */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) {
    PlText(text, PlType.display, modifier = modifier.padding(horizontal = PAGE_INSET))
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
fun LoadingBox() {
    Centered { CircularProgressIndicator(Modifier.size(28.dp), color = Pl.accent, strokeWidth = 2.dp) }
}

/** Пусто или сбой: значок, заголовок, пояснение и кнопка по центру; лишнее можно не давать. */
@Composable
fun EmptyState(
    @DrawableRes icon: Int?,
    title: String?,
    text: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Centered {
        if (icon != null) {
            PlIcon(icon, 40.dp, Pl.text3)
            Spacer(Modifier.height(8.dp))
        }
        if (title != null) PlText(title, PlType.title, textAlign = TextAlign.Center)
        if (text != null) {
            PlText(text, PlType.secondary, Pl.text2, Modifier.widthIn(max = 280.dp), textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(8.dp))
            action()
        }
    }
}

/** Ошибка загрузки: понятный текст и «Повторить». */
@Composable
fun ErrorState(message: String, onRetry: () -> Unit) {
    EmptyState(R.drawable.ic_about, title = null, text = message) {
        PlButton("Повторить", kind = ButtonKind.Secondary, height = 44.dp, icon = R.drawable.ic_retry, onClick = onRetry)
    }
}

/**
 * Поле ввода 48 dp: заливка без рамки, в фокусе — тонкая рамка акцентом.
 * [trailing] — например, кнопка очистки.
 */
@Composable
fun PlField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(Radius.card)
    val accent = Pl.accent
    val fill = Pl.tint(SECONDARY_TINT)
    val hint = Pl.text3
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().height(48.dp),
        enabled = enabled,
        singleLine = true,
        textStyle = PlType.body.copy(color = if (enabled) Pl.text else Pl.textDisabled),
        cursorBrush = SolidColor(accent),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        interactionSource = source,
        decorationBox = { input ->
            Row(
                Modifier
                    .clip(shape)
                    .background(fill)
                    // Прозрачную рамку не рисуем: она съедала бы пиксель заливки по краю.
                    .then(if (focused) Modifier.border(1.dp, accent, shape) else Modifier)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) PlIcon(icon, 18.dp, hint)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) PlText(placeholder, PlType.body, hint, maxLines = 1)
                    input()
                }
                trailing?.invoke()
            }
        },
    )
}
