package ru.plastinka.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.view.Window
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import ru.plastinka.R
import ru.plastinka.data.Prefs

/**
 * Готовые акценты интерфейса: порядок, ключи и цвета те же, что на десктопе
 * (src/ui/theme.rs). [rgb] — исходный цвет `0xRRGGBB`; интерфейс берёт из него оттенки
 * [AccentShades], образцы в настройках — исходный.
 */
enum class Accent(val key: String, val title: String, val rgb: Int) {
    Red("red", "Красный", 0xFA2D48),
    Orange("orange", "Оранжевый", 0xFF8A3D),
    Yellow("yellow", "Жёлтый", 0xFFC53D),
    Green("green", "Зелёный", 0x3CCB7F),
    Teal("teal", "Бирюзовый", 0x3DD6C3),
    Blue("blue", "Синий", 0x3D8BFF),
    Violet("violet", "Фиолетовый", 0x9D7BFF),
    Pink("pink", "Розовый", 0xFF4F9A),
    ;

    val color: Color get() = Color(0xFF000000.toInt() or rgb)

    companion object {
        /** Непонятное или пустое значение — красный по умолчанию. */
        fun fromKey(key: String?): Accent {
            val clean = key?.trim().orEmpty()
            return entries.firstOrNull { it.key.equals(clean, ignoreCase = true) } ?: Red
        }
    }
}

/**
 * Выбранный акцент: готовый или свой цвет. Состояние Compose, смена сразу
 * перекрашивает интерфейс. В настройках одна строка: ключ готового акцента
 * (`red`) или `#RRGGBB`; непонятное значение — красный.
 */
object AccentState {
    /** Готовый акцент; когда выбран свой цвет, не используется. */
    var preset by mutableStateOf(Accent.Red)
        private set

    /** Свой цвет `0xRRGGBB`, как его выбрал пользователь, или `null`. */
    var custom by mutableStateOf<Int?>(null)
        private set

    /** Исходный цвет выбора `0xRRGGBB`: для образцов и окна выбора цвета. */
    val rgb: Int get() = custom ?: preset.rgb

    /** Исходный цвет выбора, без подгонки под тон. */
    val color: Color get() = Color(0xFF000000.toInt() or rgb)

    /** Название для подписи: «Красный» или «Свой цвет». */
    val title: String get() = if (custom != null) "Свой цвет" else preset.title

    /** После [Prefs.load]. */
    fun load() {
        val key = Prefs.accentKey()
        val parsed = key?.let(ColorMath::parseHex)
        if (parsed != null) {
            custom = parsed
            preset = Accent.Red
        } else {
            custom = null
            preset = Accent.fromKey(key)
        }
    }

    fun selectPreset(accent: Accent) {
        custom = null
        preset = accent
        Prefs.saveAccentKey(accent.key)
    }

    /** Свой цвет сохраняется как выбран; под палитру его подгоняет [AccentShades]. */
    fun selectCustom(rgb: Int) {
        val value = rgb and 0xFFFFFF
        custom = value
        Prefs.saveAccentKey(ColorMath.formatHex(value))
    }
}

/**
 * Выбранная тема: семейство и режим тона. Состояние Compose; ключи в настройках
 * `theme` и `theme_mode` те же, что в `config.toml` десктопа.
 */
object ThemeState {
    var family by mutableStateOf(Family.Classic)
        private set

    var mode by mutableStateOf(ThemeMode.Dark)
        private set

    /** После [Prefs.load]. */
    fun load() {
        family = Family.fromKey(Prefs.themeKey())
        mode = ThemeMode.fromKey(Prefs.themeModeKey())
    }

    fun selectFamily(value: Family) {
        family = value
        Prefs.saveThemeKey(value.key)
    }

    fun selectMode(value: ThemeMode) {
        mode = value
        Prefs.saveThemeModeKey(value.key)
    }

    /** «Сбросить всё»: «Классика» и тёмная. */
    fun reset() {
        selectFamily(Family.Classic)
        selectMode(ThemeMode.Dark)
    }

    /** Тон окна: по режиму, «Как в системе» — по [systemDark]. */
    fun tone(systemDark: Boolean): Tone = mode.tone(systemDark)
}

/** Цвет значка или текста на произвольном фоне: по яркости, как на акценте. */
fun onColorFor(background: Color): Color {
    val luma = 0.299f * background.red + 0.587f * background.green + 0.114f * background.blue
    return if (luma > 0.6f) Pl.darkText else Color.White
}

private fun rgbColor(rgb: Int) = Color(0xFF000000.toInt() or (rgb and 0xFFFFFF))

/** Цвета одного тона одной палитры плюс оттенки акцента, посчитанные под неё. */
@Immutable
class PlScheme(val tone: Tone, colors: PlColors, accentRgb: Int) {
    /** Палитра как есть: чтобы посчитать оттенки другого акцента (окно выбора цвета). */
    val palette = colors
    val bg = rgbColor(colors.bg)
    val surface1 = rgbColor(colors.surface1)
    val surface2 = rgbColor(colors.surface2)
    val surface3 = rgbColor(colors.surface3)
    val surface4 = rgbColor(colors.surface4)
    val popover = rgbColor(colors.popover)
    val border = rgbColor(colors.border)
    val outline = rgbColor(colors.outline)
    val text = rgbColor(colors.textPrimary)
    val text2 = rgbColor(colors.textSecondary)
    val text3 = rgbColor(colors.textTertiary)
    val textDisabled = rgbColor(colors.textDisabled)
    val error = if (tone == Tone.Dark) Color(0xFFFF7A7A) else Color(0xFFAE2019)
    val errorSoft = error.copy(alpha = 0.12f)
    val growth = if (tone == Tone.Dark) Color(0xFF4CD07D) else Color(0xFF198F4A)
    private val shades = AccentShades.of(accentRgb, colors)
    val accent = rgbColor(shades.mark)
    val accentText = rgbColor(shades.text)
    val accentFill = rgbColor(shades.fill)
    val accentPressed = rgbColor(shades.pressed)
    val accentSoft = accent.copy(alpha = 0.14f)
    val onAccent = rgbColor(shades.onFill)

    /** Подсветка выбранного пункта меню: меню лежит на базе, а в светлом тоне база серая. */
    val baseSelected = if (tone == Tone.Dark) surface2 else surface1

    /** Затемнение под шторками и диалогами: как `scrim()` на десктопе. */
    val scrim = if (tone == Tone.Dark) Color(0xB8000000) else Color(0x660F0F14)

    /** Цвет текста с прозрачностью [alpha]: на любой поверхности даёт следующую ступень. */
    fun tint(alpha: Float): Color = text.copy(alpha = alpha)

    /** Тень слабее в светлом тоне: вдвое, как на десктопе. */
    fun shadowAlpha(dark: Float): Float = if (tone == Tone.Dark) dark else dark * 0.5f

    companion object {
        fun build(family: Family, tone: Tone): PlScheme = PlScheme(tone, family.colors(tone), AccentState.rgb)
    }
}

/** Material-схема по цветам [s]: тот же тон, те же поверхности, без подкраски акцентом. */
private fun materialScheme(s: PlScheme): ColorScheme {
    val base = if (s.tone == Tone.Dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = s.accentFill,
        onPrimary = s.onAccent,
        secondary = s.accentFill,
        onSecondary = s.onAccent,
        tertiary = s.accentFill,
        background = s.bg,
        onBackground = s.text,
        surface = s.surface1,
        onSurface = s.text,
        surfaceVariant = s.surface3,
        onSurfaceVariant = s.text2,
        surfaceTint = Color.Transparent,
        surfaceContainer = s.popover,
        surfaceContainerHigh = s.popover,
        surfaceContainerHighest = s.popover,
        surfaceContainerLow = s.popover,
        surfaceContainerLowest = s.popover,
        outline = s.outline,
        outlineVariant = s.border,
        error = s.error,
    )
}

/** Цвета текущей области; по умолчанию «Классика», тёмная. */
val LocalPl = staticCompositionLocalOf {
    PlScheme(Tone.Dark, Family.Classic.colors(Tone.Dark), Accent.Red.rgb)
}

/**
 * Токены цвета макета. Читаются только в composable-области: цвета зависят от выбранной
 * темы и от области (см. [PlDarkScope]). В лямбдах `drawBehind` и обработчиках цвет
 * поднимают в локальную `val` снаружи.
 */
object Pl {
    val bg: Color @Composable @ReadOnlyComposable get() = LocalPl.current.bg
    val surface1: Color @Composable @ReadOnlyComposable get() = LocalPl.current.surface1
    val surface2: Color @Composable @ReadOnlyComposable get() = LocalPl.current.surface2
    val surface3: Color @Composable @ReadOnlyComposable get() = LocalPl.current.surface3
    val surface4: Color @Composable @ReadOnlyComposable get() = LocalPl.current.surface4
    val popover: Color @Composable @ReadOnlyComposable get() = LocalPl.current.popover
    val border: Color @Composable @ReadOnlyComposable get() = LocalPl.current.border
    val outline: Color @Composable @ReadOnlyComposable get() = LocalPl.current.outline
    val text: Color @Composable @ReadOnlyComposable get() = LocalPl.current.text
    val text2: Color @Composable @ReadOnlyComposable get() = LocalPl.current.text2
    val text3: Color @Composable @ReadOnlyComposable get() = LocalPl.current.text3
    val textDisabled: Color @Composable @ReadOnlyComposable get() = LocalPl.current.textDisabled
    val error: Color @Composable @ReadOnlyComposable get() = LocalPl.current.error
    val errorSoft: Color @Composable @ReadOnlyComposable get() = LocalPl.current.errorSoft
    val growth: Color @Composable @ReadOnlyComposable get() = LocalPl.current.growth
    val darkText = Color(0xFF0A0A0A)

    /** Акцент для значков и сыгранной части дорожки: контраст с поверхностями не меньше 3:1. */
    val accent: Color @Composable @ReadOnlyComposable get() = LocalPl.current.accent

    /** Акцент для текста: контраст не меньше 4,5:1. */
    val accentText: Color @Composable @ReadOnlyComposable get() = LocalPl.current.accentText

    /** Заливка главной кнопки и она же при нажатии. */
    val accentFill: Color @Composable @ReadOnlyComposable get() = LocalPl.current.accentFill
    val accentPressed: Color @Composable @ReadOnlyComposable get() = LocalPl.current.accentPressed
    val accentSoft: Color @Composable @ReadOnlyComposable get() = LocalPl.current.accentSoft

    /** Цвет текста и значка на [accentFill]. */
    val onAccent: Color @Composable @ReadOnlyComposable get() = LocalPl.current.onAccent

    val baseSelected: Color @Composable @ReadOnlyComposable get() = LocalPl.current.baseSelected
    val scrim: Color @Composable @ReadOnlyComposable get() = LocalPl.current.scrim
    val tone: Tone @Composable @ReadOnlyComposable get() = LocalPl.current.tone
    val isLight: Boolean @Composable @ReadOnlyComposable get() = LocalPl.current.tone == Tone.Light

    /** Цвет текста с прозрачностью [alpha]: заливка кнопок без акцента, поля, несыгранная дорожка. */
    @Composable
    @ReadOnlyComposable
    fun tint(alpha: Float): Color = LocalPl.current.tint(alpha)

    /** Альфа тени: в светлом тоне вдвое меньше. */
    @Composable
    @ReadOnlyComposable
    fun shadowAlpha(dark: Float): Float = LocalPl.current.shadowAlpha(dark)
}

/** Сколько тёмных областей на экране сейчас: пока хоть одна есть, значки системных панелей светлые. */
object DarkAreas {
    var count by mutableIntStateOf(0)
        private set

    fun enter() {
        count += 1
    }

    fun leave() {
        count = maxOf(0, count - 1)
    }
}

/**
 * Тёмная область: полноэкранный плеер, мини-плеер и другие слои на затемнённой обложке
 * всегда тёмные, как на десктопе (`dark_scope`): тёмный тон текущего семейства
 * и тёмная Material-схема.
 */
@Composable
fun PlDarkScope(content: @Composable () -> Unit) {
    val family = ThemeState.family
    val scheme = remember(family, AccentState.preset, AccentState.custom) { PlScheme.build(family, Tone.Dark) }
    DisposableEffect(Unit) {
        DarkAreas.enter()
        onDispose { DarkAreas.leave() }
    }
    CompositionLocalProvider(LocalPl provides scheme) {
        MaterialTheme(colorScheme = materialScheme(scheme), typography = MaterialTheme.typography, content = content)
    }
}

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_extrabold, FontWeight.ExtraBold),
)

/** Inter для крупных кеглей: плотные пробелы и мелкие детали. */
val InterDisplay = FontFamily(Font(R.font.inter_display_bold, FontWeight.Bold))

private fun style(
    weight: FontWeight,
    size: Int,
    line: Int,
    tracking: Double = 0.0,
    family: FontFamily = Inter,
) = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.em,
)

private fun displayStyle(size: Int, line: Int, tracking: Double = 0.0) =
    style(FontWeight.Bold, size, line, tracking, InterDisplay)

/** Шкала текста. В Medium и Display Bold нет `tnum`: время набирают стилями на Regular и SemiBold. */
object PlType {
    val hero = displayStyle(40, 46)
    val display = displayStyle(30, 36)
    val playerTitle = displayStyle(28, 34)
    val heading = displayStyle(24, 30)
    val title = style(FontWeight.SemiBold, 20, 26)
    val headline = style(FontWeight.SemiBold, 17, 22)
    val subhead = style(FontWeight.Medium, 17, 22)
    val body = style(FontWeight.Normal, 16, 22)
    val bodyMedium = style(FontWeight.Medium, 16, 22)
    val bodyStrong = style(FontWeight.SemiBold, 16, 22)
    val secondary = style(FontWeight.Normal, 14, 18)
    val secondaryMedium = style(FontWeight.Medium, 14, 18)
    val secondaryStrong = style(FontWeight.SemiBold, 14, 18)
    val caption = style(FontWeight.Normal, 12, 16)
    val captionStrong = style(FontWeight.SemiBold, 12, 16)
    val micro = style(FontWeight.SemiBold, 11, 14, 0.02)
    val badge = style(FontWeight.Bold, 9, 12)
    val lyrics = style(FontWeight.ExtraBold, 25, 32)
    val lyricsPanel = style(FontWeight.Bold, 20, 26)
    val code = displayStyle(38, 46, 0.06)
}

/** Material-типографика на Inter, чтобы старые экраны не выбивались из шрифта. */
private fun interTypography(): Typography {
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.copy(fontFamily = Inter),
        displayMedium = base.displayMedium.copy(fontFamily = Inter),
        displaySmall = base.displaySmall.copy(fontFamily = Inter),
        headlineLarge = base.headlineLarge.copy(fontFamily = Inter),
        headlineMedium = base.headlineMedium.copy(fontFamily = Inter),
        headlineSmall = base.headlineSmall.copy(fontFamily = Inter),
        titleLarge = base.titleLarge.copy(fontFamily = Inter),
        titleMedium = base.titleMedium.copy(fontFamily = Inter),
        titleSmall = base.titleSmall.copy(fontFamily = Inter),
        bodyLarge = base.bodyLarge.copy(fontFamily = Inter),
        bodyMedium = base.bodyMedium.copy(fontFamily = Inter),
        bodySmall = base.bodySmall.copy(fontFamily = Inter),
        labelLarge = base.labelLarge.copy(fontFamily = Inter),
        labelMedium = base.labelMedium.copy(fontFamily = Inter),
        labelSmall = base.labelSmall.copy(fontFamily = Inter),
    )
}

private fun Context.findActivityWindow(): Window? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current.window
        current = current.baseContext
    }
    return null
}

/** Тон окна по настройкам и теме системы (для «Как в системе»). */
@Composable
fun rememberWindowTone(): Tone = ThemeState.tone(isSystemInDarkTheme())

@Composable
fun PlastinkaTheme(content: @Composable () -> Unit) {
    // Тема и акцент читаются из настроек в PlastinkaApp до показа окна.
    val tone = rememberWindowTone()
    val family = ThemeState.family
    val scheme = remember(family, tone, AccentState.preset, AccentState.custom) {
        PlScheme.build(family, tone)
    }
    val typography = remember { interTypography() }
    // Фон окна под Compose (виден при повороте и перерисовке) — цвет темы, а не чёрный из манифеста.
    val window = LocalContext.current.findActivityWindow()
    val windowBg = scheme.bg.toArgb()
    SideEffect { window?.setBackgroundDrawable(ColorDrawable(windowBg)) }
    CompositionLocalProvider(LocalPl provides scheme) {
        MaterialTheme(colorScheme = materialScheme(scheme), typography = typography, content = content)
    }
}
