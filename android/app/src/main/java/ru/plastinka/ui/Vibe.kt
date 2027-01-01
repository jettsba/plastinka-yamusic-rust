package ru.plastinka.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import ru.plastinka.data.VibeColors

/**
 * VibeColorizer: цвет «Моей волны» и спектра под обложку играющего трека. Портировано из
 * десктопного клиента (src/plugins/vibe.rs): преобладающий цвет обложки →
 * `derivedColors.accent` → `derivedColors.average` → оттенок `hue`; любой цвет приводится
 * к яркому и читаемому на чёрном ([lift]).
 */
object Vibe {

    /** Насыщенность и светлота цвета из оттенка: на чёрном это акцент, а не кислотный цвет. */
    private const val HUE_SATURATION = 0.55f
    private const val HUE_LIGHTNESS = 0.5f

    /** Пределы светлоты читаемого цвета и минимальная насыщенность у цветных. */
    internal const val MIN_LIGHTNESS = 0.53f
    internal const val MAX_LIGHTNESS = 0.76f
    internal const val MIN_SATURATION = 0.64f

    /** Ниже этой яркости (как её видит глаз) цвет кажется тёмным: так бывает у синего и фиолетового. */
    internal const val MIN_LUMINANCE = 0.17f
    private const val LIGHTNESS_STEP = 0.01f

    /** Цвета из метаданных ниже этой насыщенности считаем серыми и пропускаем. */
    private const val GRAY_BELOW = 0.08f

    /** Секторов оттенка по 10 градусов. */
    private const val SECTORS = 36

    /**
     * Цвет трека. `coverRgb` — преобладающий цвет обложки `0xRRGGBB` ([dominantRgb]); без него
     * (нет обложки или она чёрно-белая) берутся цвета из ответа сервиса. `fallback` — акцент
     * темы, если ни один источник не дал цвета.
     */
    fun pick(vibe: VibeColors?, coverRgb: Int?, fallback: Color): Color {
        // Цвет обложки на серость не проверяем: это уже сделал [dominantRgb],
        // и слабый общий оттенок тоже годится.
        val colored = { color: Color -> toHsl(color).second >= GRAY_BELOW }
        val color = coverRgb?.let { Color(0xFF000000.toInt() or (it and 0xFFFFFF)) }
            ?: vibe?.accent?.let(::parseHex)?.takeIf(colored)
            ?: vibe?.average?.let(::parseHex)?.takeIf(colored)
            ?: vibe?.hue?.let(::fromHue)
            ?: return fallback
        return lift(color.copy(alpha = 1f))
    }

    /** `#RRGGBB` или `#RRGGBBAA`. */
    fun parseHex(text: String): Color? {
        if (!text.startsWith("#")) return null
        val digits = text.substring(1)
        if (digits.length != 6 && digits.length != 8) return null
        if (digits.any { Character.digit(it, 16) < 0 }) return null
        val channel = { at: Int -> digits.substring(at, at + 2).toInt(16) }
        val alpha = if (digits.length == 8) channel(6) else 255
        return Color(channel(0), channel(2), channel(4), alpha)
    }

    /** Оттенок в градусах (0–360, по кругу). */
    fun fromHue(hue: Double): Color? {
        if (!hue.isFinite()) return null
        val degrees = (((hue % 360.0) + 360.0) % 360.0).toFloat()
        return fromHsl(degrees, HUE_SATURATION, HUE_LIGHTNESS)
    }

    /**
     * Приводит цвет к яркому и читаемому на чёрном: насыщенность не ниже минимума, светлота
     * в пределах, тёмные оттенки светлее. У чисто серого оттенка нет, насыщать его нечем.
     */
    fun lift(color: Color): Color {
        val (hue, saturation, raw) = toHsl(color)
        val nextSaturation = if (saturation > 0f) maxOf(saturation, MIN_SATURATION) else 0f
        var lightness = raw.coerceIn(MIN_LIGHTNESS, MAX_LIGHTNESS)
        var lifted = fromHsl(hue, nextSaturation, lightness)
        while (lifted.luminance() < MIN_LUMINANCE && lightness < MAX_LIGHTNESS) {
            lightness = minOf(lightness + LIGHTNESS_STEP, MAX_LIGHTNESS)
            lifted = fromHsl(hue, nextSaturation, lightness)
        }
        return lifted.copy(alpha = color.alpha)
    }

    /** Голоса пикселей одного сектора оттенка (или группы соседних). */
    private class Bin {
        var votes = 0L

        /** Сумма `votes * range`: по ней выбираем группу. */
        var weight = 0L

        /** Сумма `votes * range²`: вес пикселя в среднем цвете. */
        var purity = 0L
        var red = 0L
        var green = 0L
        var blue = 0L

        fun add(other: Bin) {
            votes += other.votes
            weight += other.weight
            purity += other.purity
            red += other.red
            green += other.green
            blue += other.blue
        }
    }

    /**
     * Преобладающий насыщенный оттенок обложки (пиксели ARGB) как `0xRRGGBB`. Разные по
     * яркости участки одного цвета голосуют вместе; соседние сектора объединяются по кругу,
     * чтобы красный не терял голоса на стыке. Яркое пятно важнее большого блёклого поля.
     * Серое не возвращается: `null` — обложка чёрно-белая.
     */
    fun dominantRgb(pixels: IntArray): Int? {
        val bins = Array(SECTORS) { Bin() }
        var total = 0L
        for (pixel in pixels) {
            val votes = (pixel ushr 24).toLong()
            if (votes == 0L) continue
            total += votes
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            val high = maxOf(r, g, b)
            val range = high - minOf(r, g, b)
            if (high < 60 || range < 24) continue
            // Считаем в целых числах с округлением.
            val (base, diff) = when (high) {
                r -> 0 to g - b
                g -> 12 to b - r
                else -> 24 to r - g
            }
            val sector = (base + (6 * diff + range / 2).floorDiv(range)).mod(SECTORS)
            val bin = bins.getOrNull(sector) ?: continue
            bin.votes += votes
            bin.weight += votes * range
            // Внутри победившей группы отдаём больше веса чистым оттенкам.
            val purity = votes * range * range
            bin.purity += purity
            bin.red += purity * r
            bin.green += purity * g
            bin.blue += purity * b
        }
        if (total == 0L) return null
        var best = Bin()
        for (start in 0 until SECTORS) {
            val group = Bin()
            for (step in 0 until 3) bins.getOrNull((start + step) % SECTORS)?.let(group::add)
            // При равном весе берётся последняя группа, как `max_by_key` на десктопе.
            if (group.weight >= best.weight) best = group
        }
        // Заметная часть обложки (от 1/40) или маленькое, но яркое пятно
        // (от 1/200 со средним размахом каналов от 70).
        val large = best.votes * 40 >= total
        val vivid = best.votes * 200 >= total && best.weight >= best.votes * 70
        if ((large || vivid) && best.purity > 0) {
            return rgb(best.red / best.purity, best.green / best.purity, best.blue / best.purity)
        }
        // Ярких цветов нет: годится слабый общий оттенок всей обложки.
        val average = averageRgb(pixels) ?: return null
        val r = (average shr 16) and 0xFF
        val g = (average shr 8) and 0xFF
        val b = average and 0xFF
        val high = maxOf(r, g, b)
        val range = high - minOf(r, g, b)
        return average.takeIf { range >= 5 && range * 16 >= high }
    }

    /** Средний цвет пикселей ARGB как `0xRRGGBB`; полностью прозрачные не считаются. */
    fun averageRgb(pixels: IntArray): Int? {
        var r = 0L
        var g = 0L
        var b = 0L
        var count = 0L
        for (pixel in pixels) {
            if ((pixel ushr 24) == 0) continue
            r += (pixel shr 16) and 0xFF
            g += (pixel shr 8) and 0xFF
            b += pixel and 0xFF
            count++
        }
        if (count == 0L) return null
        return rgb(r / count, g / count, b / count)
    }

    private fun rgb(r: Long, g: Long, b: Long): Int = (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()

    /** (оттенок в градусах, насыщенность, светлота). */
    internal fun toHsl(color: Color): Triple<Float, Float, Float> {
        val (r, g, b) = Triple(color.red, color.green, color.blue)
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val lightness = (max + min) / 2f
        val delta = max - min
        if (delta < 1e-6f) return Triple(0f, 0f, lightness)
        val saturation = delta / (1f - kotlin.math.abs(2f * lightness - 1f)).coerceAtLeast(1e-6f)
        val hue = when {
            kotlin.math.abs(max - r) < 1e-6f -> ((g - b) / delta).mod(6f)
            kotlin.math.abs(max - g) < 1e-6f -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
        return Triple(hue * 60f, saturation.coerceIn(0f, 1f), lightness)
    }

    internal fun fromHsl(hue: Float, saturation: Float, lightness: Float): Color {
        val chroma = (1f - kotlin.math.abs(2f * lightness - 1f)) * saturation
        val sector = hue.mod(360f) / 60f
        val x = chroma * (1f - kotlin.math.abs(sector.mod(2f) - 1f))
        val (r, g, b) = when {
            sector < 1f -> Triple(chroma, x, 0f)
            sector < 2f -> Triple(x, chroma, 0f)
            sector < 3f -> Triple(0f, chroma, x)
            sector < 4f -> Triple(0f, x, chroma)
            sector < 5f -> Triple(x, 0f, chroma)
            else -> Triple(chroma, 0f, x)
        }
        val m = lightness - chroma / 2f
        return Color(r + m, g + m, b + m)
    }
}
