package ru.plastinka.ui

import kotlin.math.pow
import kotlin.math.roundToInt

// Модель тем: тон, режим, семейства и 24 палитры. Значения те же, что на десктопе
// (src/ui/theme.rs), цветовая математика — чистые функции на `Int` RGB без Compose,
// чтобы гонять их в JVM-тестах.

/** Тон схемы: тёмный или светлый. */
enum class Tone { Dark, Light }

/** Режим тона в настройках: свой выбор или как в системе. Ключи как в `config.toml` десктопа. */
enum class ThemeMode(val key: String, val title: String) {
    Dark("dark", "Тёмная"),
    Light("light", "Светлая"),
    System("system", "Как в системе"),
    ;

    /** Итоговый тон; [systemDark] — сообщила ли система тёмную тему. */
    fun tone(systemDark: Boolean): Tone = when (this) {
        Dark -> Tone.Dark
        Light -> Tone.Light
        System -> if (systemDark) Tone.Dark else Tone.Light
    }

    companion object {
        /** Пробелы и регистр не важны; непонятное значение — тёмная. */
        fun fromKey(key: String?): ThemeMode {
            val clean = key?.trim().orEmpty()
            return entries.firstOrNull { it.key.equals(clean, ignoreCase = true) } ?: Dark
        }
    }
}

/** Цвета окна одной палитры, `0xRRGGBB`: фон, четыре поверхности, всплывающая карточка, рамка, контур и четыре цвета текста. */
class PlColors(hex: IntArray) {
    val bg = hex[0]
    val surface1 = hex[1]
    val surface2 = hex[2]
    val surface3 = hex[3]
    val surface4 = hex[4]
    val popover = hex[5]
    val border = hex[6]
    val outline = hex[7]
    val textPrimary = hex[8]
    val textSecondary = hex[9]
    val textTertiary = hex[10]
    val textDisabled = hex[11]

    /** Все цвета по порядку, как в таблице [Palettes]. */
    fun toList(): List<Int> = listOf(
        bg, surface1, surface2, surface3, surface4, popover, border, outline,
        textPrimary, textSecondary, textTertiary, textDisabled,
    )
}

/** Цветовое семейство: у каждого есть тёмный и светлый тон. Порядок — как в настройках. */
enum class Family(val key: String, val title: String) {
    Classic("classic", "Классика"),
    Graphite("graphite", "Графит"),
    Coffee("coffee", "Кофе"),
    Slate("slate", "Сланец"),
    Midnight("midnight", "Полночь"),
    Ocean("ocean", "Океан"),
    Forest("forest", "Лес"),
    Matcha("matcha", "Матча"),
    Amber("amber", "Янтарь"),
    Dusk("dusk", "Закат"),
    Sakura("sakura", "Сакура"),
    Velvet("velvet", "Бархат"),
    ;

    /** Цвета семейства в заданном тоне. */
    fun colors(tone: Tone): PlColors = Palettes.get(this, tone)

    companion object {
        /** Пробелы и регистр не важны; неизвестное семейство — «Классика». */
        fun fromKey(key: String?): Family {
            val clean = key?.trim().orEmpty()
            return entries.firstOrNull { it.key.equals(clean, ignoreCase = true) } ?: Classic
        }
    }
}

/** Палитры: для каждого семейства по порядку [Family] тёмная, затем светлая. */
object Palettes {
    /**
     * Порядок цветов: фон, четыре поверхности, всплывающая карточка, рамка, контур, четыре цвета
     * текста. В светлом тоне база темнее островов: белое содержимое лежит на сером окне.
     */
    internal val table: List<IntArray> = listOf(
    // classic, dark
    intArrayOf(0x000000, 0x0F0F11, 0x19191C, 0x232327, 0x2F2F34, 0x1B1B1F, 0x212125, 0x3A3A40, 0xF4F4F5, 0xACACB2, 0x8C8C93, 0x5A5A61),
    // classic, light
    intArrayOf(0xECECEF, 0xFFFFFF, 0xF2F2F4, 0xE6E6EA, 0xD8D8DD, 0xFFFFFF, 0xE2E2E6, 0xCDCDD3, 0x121214, 0x515157, 0x65656B, 0xA2A2A8),
    // graphite, dark
    intArrayOf(0x131417, 0x1C1D20, 0x242528, 0x2C2D31, 0x36383B, 0x242528, 0x292A2D, 0x3D3F43, 0xEEF0F3, 0xABADB0, 0x909194, 0x646669),
    // graphite, light
    intArrayOf(0xE1E3E5, 0xF9F9FA, 0xE9EAEC, 0xE1E3E5, 0xD9DBDE, 0xFCFDFD, 0xDDDEE1, 0xC8CACD, 0x16181C, 0x545559, 0x626467, 0x9EA0A3),
    // coffee, dark
    intArrayOf(0x13100E, 0x1C1816, 0x241F1C, 0x2C2723, 0x36302C, 0x241F1C, 0x292421, 0x3D3732, 0xF4EFEA, 0xAFABA7, 0x938F8B, 0x676360),
    // coffee, light
    intArrayOf(0xEAE5DF, 0xFCFAF7, 0xF0ECE6, 0xEAE5DF, 0xE2DDD8, 0xFEFDFC, 0xE5E0DB, 0xD3CEC7, 0x1F1A15, 0x5C5752, 0x696661, 0xA6A19C),
    // slate, dark
    intArrayOf(0x0E1418, 0x151C20, 0x1B2227, 0x222A2F, 0x2A3238, 0x1B2227, 0x1F272C, 0x30393F, 0xEBF1F5, 0xA7ADB1, 0x8C9296, 0x60666A),
    // slate, light
    intArrayOf(0xDDE4E9, 0xF6F9FB, 0xE4EAEF, 0xDDE4E9, 0xD6DDE3, 0xFBFCFD, 0xD9E0E5, 0xC5CED6, 0x141C22, 0x51585D, 0x5F666A, 0x9BA1A5),
    // midnight, dark
    intArrayOf(0x090E1A, 0x101624, 0x161C2C, 0x1C2335, 0x242C3F, 0x161C2C, 0x1A2031, 0x293247, 0xEAF0FF, 0xA5ABB9, 0x898F9D, 0x5D626F),
    // midnight, light
    intArrayOf(0xDDE4EF, 0xF7F9FD, 0xE5EBF5, 0xDDE4EF, 0xD5DDEA, 0xFCFDFE, 0xD8E0EC, 0xC3CDDD, 0x0F1A2E, 0x4D5767, 0x5D6574, 0x99A1AD),
    // ocean, dark
    intArrayOf(0x03181D, 0x092026, 0x0E272D, 0x142F35, 0x1B383F, 0x0E272D, 0x122C32, 0x203F46, 0xE4F4F7, 0x9FB1B4, 0x839599, 0x576A6E),
    // ocean, light
    intArrayOf(0xD3E7EB, 0xF2FAFB, 0xDBEDF0, 0xD3E7EB, 0xCAE1E5, 0xFAFDFD, 0xCEE3E7, 0xB8D3D8, 0x082830, 0x466168, 0x51686E, 0x91A6AB),
    // forest, dark
    intArrayOf(0x07140D, 0x0D1D14, 0x12241A, 0x182C20, 0x1F3528, 0x12241A, 0x16281E, 0x243C2E, 0xE6F3EA, 0xA2AFA6, 0x86938B, 0x5A675F),
    // forest, light
    intArrayOf(0xD8E8DD, 0xF4FAF6, 0xE0EEE4, 0xD8E8DD, 0xD0E2D5, 0xFBFDFB, 0xD3E4D8, 0xBED4C5, 0x0E2416, 0x4B5F52, 0x56665B, 0x96A69B),
    // matcha, dark
    intArrayOf(0x111407, 0x191D0E, 0x202413, 0x272C19, 0x303520, 0x202413, 0x242916, 0x373D25, 0xEEF2E2, 0xAAAE9F, 0x8F9384, 0x636758),
    // matcha, light
    intArrayOf(0xE5E8D0, 0xF9FAF0, 0xEBEED8, 0xE5E8D0, 0xDEE2C8, 0xFCFDF9, 0xE0E5CB, 0xD0D5B6, 0x1D220D, 0x595D48, 0x616552, 0xA1A590),
    // amber, dark
    intArrayOf(0x161007, 0x1F180D, 0x271F12, 0x2F2617, 0x3A2F1E, 0x271F12, 0x2C2315, 0x413623, 0xF6EFE3, 0xB2ABA0, 0x968F84, 0x696359),
    // amber, light
    intArrayOf(0xEFE6D4, 0xFDFAF2, 0xF5ECDC, 0xEFE6D4, 0xEADFCB, 0xFEFDFA, 0xECE2CF, 0xDDD1B9, 0x2A1F0C, 0x655B49, 0x6B6353, 0xACA393),
    // dusk, dark
    intArrayOf(0x190C07, 0x23130D, 0x2B1912, 0x332018, 0x3E281F, 0x2B1912, 0x301D16, 0x462E24, 0xFAEDE6, 0xB5A8A2, 0x998C86, 0x6D605A),
    // dusk, light
    intArrayOf(0xF2DFD4, 0xFEF7F2, 0xF7E6DC, 0xF2DFD4, 0xEDD8CC, 0xFFFCFA, 0xEFDBCF, 0xE1C8BB, 0x2E1810, 0x68544C, 0x6F5D56, 0xAE9D94),
    // sakura, dark
    intArrayOf(0x190A11, 0x231119, 0x2B1720, 0x331D27, 0x3E2530, 0x2B1720, 0x301B24, 0x462B37, 0xFAECF1, 0xB5A7AD, 0x998B91, 0x6D5E64),
    // sakura, light
    intArrayOf(0xF2DEE6, 0xFEF7FA, 0xF7E5ED, 0xF2DEE6, 0xEDD6E0, 0xFFFCFD, 0xEFD9E2, 0xE2C6D1, 0x2D1620, 0x67525B, 0x6E5C63, 0xAE9CA3),
    // velvet, dark
    intArrayOf(0x120C21, 0x1A132A, 0x201932, 0x261F3B, 0x2F2745, 0x201932, 0x241D37, 0x352C4D, 0xF0EDFB, 0xACA8B8, 0x918C9D, 0x656072),
    // velvet, light
    intArrayOf(0xE4DFF3, 0xF9F7FE, 0xEAE6F8, 0xE4DFF3, 0xDDD8EF, 0xFCFCFF, 0xE0DBF1, 0xCFC8E5, 0x1F1A33, 0x5A556C, 0x625E71, 0xA29DB0),
    )

    private val colors: List<PlColors> = table.map(::PlColors)

    fun get(family: Family, tone: Tone): PlColors {
        val index = family.ordinal * 2 + if (tone == Tone.Light) 1 else 0
        return colors.getOrNull(index) ?: colors[0]
    }
}

/** Цветовая математика на `Int` RGB (`0xRRGGBB`, старшие биты игнорируются). */
object ThemeMath {
    /** Самый маленький контраст значка или дорожки с поверхностью под ними. */
    const val MARK_CONTRAST = 3.0

    /** Самый маленький контраст текста с тем, на чём он написан. */
    const val TEXT_CONTRAST = 4.5

    /** Тёмная подпись на светлой заливке. */
    const val DARK_CAPTION = 0x0A0A0A

    private fun channel(rgb: Int, shift: Int): Double = (rgb shr shift and 0xFF) / 255.0

    /** Относительная яркость по WCAG. */
    fun luminance(rgb: Int): Double {
        fun lin(c: Double) = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        return 0.2126 * lin(channel(rgb, 16)) + 0.7152 * lin(channel(rgb, 8)) + 0.0722 * lin(channel(rgb, 0))
    }

    /** Контраст двух цветов по WCAG (от 1 до 21). */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** Смесь цветов: [t] = 0 — [from], 1 — [to]. */
    fun mix(from: Int, to: Int, t: Double): Int {
        val k = if (t.isFinite()) t.coerceIn(0.0, 1.0) else 0.0
        fun part(shift: Int): Int {
            val a = from shr shift and 0xFF
            val b = to shr shift and 0xFF
            return (a + (b - a) * k).roundToInt().coerceIn(0, 255)
        }
        return (part(16) shl 16) or (part(8) shl 8) or part(0)
    }

    /**
     * [color], который на фоне [bg] держит контраст [ratio]: шагами по 5 % подмешивает
     * белый на тёмном фоне и чёрный на светлом; не добиться — остаётся край шкалы.
     */
    fun legibleOn(color: Int, bg: Int, ratio: Double): Int {
        val clean = color and 0xFFFFFF
        val end = if (luminance(bg) < 0.18) 0xFFFFFF else 0x000000
        for (step in 0..20) {
            val shade = mix(clean, end, step * 0.05)
            if (contrast(shade, bg) >= ratio) return shade
        }
        return end
    }

    /**
     * Заливка кнопки цветом [color] и подпись на ней. Под белой подписью заливка
     * темнеет, пока подпись не станет читаться.
     */
    fun fillOf(color: Int): Pair<Int, Int> {
        val clean = color and 0xFFFFFF
        val luma = 0.299 * channel(clean, 16) + 0.587 * channel(clean, 8) + 0.114 * channel(clean, 0)
        if (luma > 0.6) return clean to DARK_CAPTION
        var fill = clean
        for (step in 0..10) {
            fill = mix(clean, 0x000000, step * 0.05)
            if (contrast(fill, 0xFFFFFF) >= TEXT_CONTRAST) break
        }
        return fill to 0xFFFFFF
    }
}

/**
 * Оттенки акцента на одной палитре. Исходный цвет показывают только образцы в
 * настройках.
 */
data class AccentShades(
    /** Значки, сыгранная часть дорожки, спектр. */
    val mark: Int,
    /** Текст акцентом. */
    val text: Int,
    /** Заливка главной кнопки. */
    val fill: Int,
    /** Заливка при нажатии. */
    val pressed: Int,
    /** Подпись и значок на заливке. */
    val onFill: Int,
) {
    companion object {
        fun of(rgb: Int, colors: PlColors): AccentShades {
            // Акцент встречается на базе, на острове и на подсвеченной строке.
            fun legible(ratio: Double): Int = listOf(colors.bg, colors.surface1, colors.surface2)
                .fold(rgb and 0xFFFFFF) { shade, surface -> ThemeMath.legibleOn(shade, surface, ratio) }
            val (fill, onFill) = ThemeMath.fillOf(rgb)
            // Заливка уходит от цвета подписи: контраст при нажатии не падает.
            val pressed = if (onFill == 0xFFFFFF) {
                ThemeMath.mix(fill, 0x000000, 0.24)
            } else {
                ThemeMath.mix(fill, 0xFFFFFF, 0.4)
            }
            return AccentShades(
                mark = legible(ThemeMath.MARK_CONTRAST),
                text = legible(ThemeMath.TEXT_CONTRAST),
                fill = fill,
                pressed = pressed,
                onFill = onFill,
            )
        }
    }
}
