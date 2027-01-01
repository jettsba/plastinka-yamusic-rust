package ru.plastinka.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.plastinka.data.VibeColors
import kotlin.math.abs

/** VibeColorizer: случаи те же, что в тестах десктопа (`src/plugins/vibe.rs`). */
class VibeTest {
    private val fallback = Color(0xFF123456)

    private fun close(a: Color, b: Color) =
        abs(a.red - b.red) < 0.01f && abs(a.green - b.green) < 0.01f && abs(a.blue - b.blue) < 0.01f

    private fun argb(r: Int, g: Int, b: Int, a: Int = 255) = (a shl 24) or (r shl 16) or (g shl 8) or b

    private fun many(count: Int, pixel: Int) = IntArray(count) { pixel }

    @Test
    fun hexWithAndWithoutAlpha() {
        assertTrue(close(Vibe.parseHex("#3A7BD5")!!, Color(0xFF3A7BD5)))
        assertTrue(abs(Vibe.parseHex("#FF000080")!!.alpha - 128f / 255f) < 0.005f)
        assertEquals(1f, Vibe.parseHex("#FF0000")!!.alpha)
        for (bad in listOf("", "3A7BD5", "#12345", "#GGGGGG", "#1234567", "rgb(1,2,3)")) {
            assertNull(bad, Vibe.parseHex(bad))
        }
    }

    @Test
    fun hueGivesModerateColor() {
        val red = Vibe.fromHue(0.0)!!
        assertTrue(red.red > red.green && red.red > red.blue)
        val blue = Vibe.fromHue(240.0)!!
        assertTrue(blue.blue > blue.red && blue.blue > blue.green)
        // Оттенок по кругу: 360 — как 0, отрицательный — тоже.
        assertTrue(close(Vibe.fromHue(360.0)!!, red))
        assertTrue(close(Vibe.fromHue(-120.0)!!, blue))
        assertNull(Vibe.fromHue(Double.NaN))
        assertTrue(red.red < 0.95f)
    }

    @Test
    fun darkAndGrayColorsAreLifted() {
        val (_, saturation, lightness) = Vibe.toHsl(Vibe.lift(Color(0xFF101820)))
        assertTrue("$lightness", lightness >= Vibe.MIN_LIGHTNESS - 0.01f)
        assertTrue("$saturation", saturation >= Vibe.MIN_SATURATION - 0.01f)
        // Слишком светлый — темнее.
        assertTrue(Vibe.toHsl(Vibe.lift(Color.White)).third <= Vibe.MAX_LIGHTNESS + 0.01f)
        // Чисто серый остаётся серым (не краснеет), но светлеет.
        val gray = Vibe.lift(Color(0xFF202020))
        assertTrue(abs(gray.red - gray.green) < 0.01f && abs(gray.green - gray.blue) < 0.01f)
        assertTrue(gray.red > 0.3f)
        // Почти серый с оттенком насыщается.
        assertTrue(Vibe.toHsl(Vibe.lift(Color(130, 135, 147))).second >= Vibe.MIN_SATURATION - 0.01f)
        // Читаемый цвет не меняется.
        val good = Color(0xFF3A7BD5)
        assertTrue(close(Vibe.lift(good), good))
    }

    @Test
    fun sourcesAreTriedInOrder() {
        val all = VibeColors("#FF0000", "#0000FF", 120.0)
        val green = Vibe.pick(all, 0x00FF00, fallback)
        assertTrue(green.green > green.red && green.green > green.blue)
        val red = Vibe.pick(all, null, fallback)
        assertTrue(red.red > red.blue)
        val noAccent = Vibe.pick(VibeColors(null, "#0000FF", 120.0), null, fallback)
        assertTrue(noAccent.blue > noAccent.red)
        // Плохой hex пропускается, берётся следующий источник.
        val bad = Vibe.pick(VibeColors("красный", null, 120.0), null, fallback)
        assertTrue(bad.green > bad.red && bad.green > bad.blue)
        val cover = Vibe.pick(null, 0x0000FF, fallback)
        assertTrue(cover.blue > cover.red)
        assertEquals(fallback, Vibe.pick(null, null, fallback))
    }

    @Test
    fun grayMetadataIsSkipped() {
        val blue = Vibe.pick(VibeColors("#808080", "#202021", 240.0), null, fallback)
        assertTrue(blue.blue > blue.red && blue.blue > blue.green)
        assertEquals(fallback, Vibe.pick(VibeColors("#808080", "#202021", null), null, fallback))
    }

    @Test
    fun dominantCountsHuesAcrossShadowsAndRedBoundary() {
        val pixels = many(30, argb(12, 12, 12)) + many(5, argb(220, 28, 12)) + many(5, argb(190, 12, 28)) +
            many(8, argb(12, 30, 240)) + many(50, argb(0, 255, 12, 0))
        val found = Vibe.dominantRgb(pixels)!!
        assertTrue((found shr 16) >= 190 && ((found shr 8) and 0xFF) <= 28 && (found and 0xFF) <= 28)
    }

    @Test
    fun grayIsNeverReturned() {
        assertNull(Vibe.dominantRgb(many(100, argb(85, 85, 85))))
        assertNull(Vibe.dominantRgb(IntArray(0)))
        assertNull(Vibe.dominantRgb(intArrayOf(argb(255, 0, 0, 0))))
        // Несколько блёклых цветных пикселей на сером — не цвет.
        assertNull(Vibe.dominantRgb(many(100, argb(85, 85, 85)) + argb(120, 90, 90)))
        // Маленькое, но яркое пятно (красная надпись) — цвет.
        assertEquals(0xFF0000, Vibe.dominantRgb(many(100, argb(85, 85, 85)) + argb(255, 0, 0)))
    }

    @Test
    fun brightSpotBeatsLargeDullField() {
        val pixels = many(60, argb(110, 80, 80)) + many(12, argb(20, 40, 230))
        assertEquals(0x1428E6, Vibe.dominantRgb(pixels))
    }

    @Test
    fun faintCastGivesTheOverallTint() {
        val tint = Vibe.dominantRgb(many(100, argb(130, 135, 147)))
        assertEquals(0x828793, tint)
        val color = Vibe.pick(null, tint, fallback)
        assertTrue("$color", color.blue > color.green && color.green > color.red)
    }

    @Test
    fun everyHueIsLiftedToReadableBrightness() {
        for (hue in 0 until 360 step 5) {
            val color = Vibe.lift(Vibe.fromHsl(hue.toFloat(), 1f, 0.1f))
            val lightness = Vibe.toHsl(color).third
            // Допуск на светлоту: цвет хранится по 8 бит на канал.
            assertTrue(
                "$hue: $color",
                color.luminance() >= Vibe.MIN_LUMINANCE || lightness >= Vibe.MAX_LIGHTNESS - 0.005f,
            )
        }
    }

    @Test
    fun averageOfPixels() {
        val pixels = intArrayOf(argb(255, 0, 0), argb(0, 0, 255), argb(9, 9, 9, 0))
        // Прозрачный пиксель не считается.
        assertEquals(0x7F007F, Vibe.averageRgb(pixels))
        assertNull(Vibe.averageRgb(IntArray(0)))
        assertNull(Vibe.averageRgb(intArrayOf(argb(1, 2, 3, 0))))
    }
}
