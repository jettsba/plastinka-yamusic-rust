package ru.plastinka.ui

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Темы и акценты: палитры совпадают с десктопными (src/ui/theme.rs), цветовая математика, ключи. */
class ThemeTest {
    /** Таблица значений из PALETTES десктопа: «семейство тон: 12 цветов». */
    private val desktop = listOf(
        "classic dark: 000000 0F0F11 19191C 232327 2F2F34 1B1B1F 212125 3A3A40 F4F4F5 ACACB2 8C8C93 5A5A61",
        "classic light: ECECEF FFFFFF F2F2F4 E6E6EA D8D8DD FFFFFF E2E2E6 CDCDD3 121214 515157 65656B A2A2A8",
        "graphite dark: 131417 1C1D20 242528 2C2D31 36383B 242528 292A2D 3D3F43 EEF0F3 ABADB0 909194 646669",
        "graphite light: E1E3E5 F9F9FA E9EAEC E1E3E5 D9DBDE FCFDFD DDDEE1 C8CACD 16181C 545559 626467 9EA0A3",
        "coffee dark: 13100E 1C1816 241F1C 2C2723 36302C 241F1C 292421 3D3732 F4EFEA AFABA7 938F8B 676360",
        "coffee light: EAE5DF FCFAF7 F0ECE6 EAE5DF E2DDD8 FEFDFC E5E0DB D3CEC7 1F1A15 5C5752 696661 A6A19C",
        "slate dark: 0E1418 151C20 1B2227 222A2F 2A3238 1B2227 1F272C 30393F EBF1F5 A7ADB1 8C9296 60666A",
        "slate light: DDE4E9 F6F9FB E4EAEF DDE4E9 D6DDE3 FBFCFD D9E0E5 C5CED6 141C22 51585D 5F666A 9BA1A5",
        "midnight dark: 090E1A 101624 161C2C 1C2335 242C3F 161C2C 1A2031 293247 EAF0FF A5ABB9 898F9D 5D626F",
        "midnight light: DDE4EF F7F9FD E5EBF5 DDE4EF D5DDEA FCFDFE D8E0EC C3CDDD 0F1A2E 4D5767 5D6574 99A1AD",
        "ocean dark: 03181D 092026 0E272D 142F35 1B383F 0E272D 122C32 203F46 E4F4F7 9FB1B4 839599 576A6E",
        "ocean light: D3E7EB F2FAFB DBEDF0 D3E7EB CAE1E5 FAFDFD CEE3E7 B8D3D8 082830 466168 51686E 91A6AB",
        "forest dark: 07140D 0D1D14 12241A 182C20 1F3528 12241A 16281E 243C2E E6F3EA A2AFA6 86938B 5A675F",
        "forest light: D8E8DD F4FAF6 E0EEE4 D8E8DD D0E2D5 FBFDFB D3E4D8 BED4C5 0E2416 4B5F52 56665B 96A69B",
        "matcha dark: 111407 191D0E 202413 272C19 303520 202413 242916 373D25 EEF2E2 AAAE9F 8F9384 636758",
        "matcha light: E5E8D0 F9FAF0 EBEED8 E5E8D0 DEE2C8 FCFDF9 E0E5CB D0D5B6 1D220D 595D48 616552 A1A590",
        "amber dark: 161007 1F180D 271F12 2F2617 3A2F1E 271F12 2C2315 413623 F6EFE3 B2ABA0 968F84 696359",
        "amber light: EFE6D4 FDFAF2 F5ECDC EFE6D4 EADFCB FEFDFA ECE2CF DDD1B9 2A1F0C 655B49 6B6353 ACA393",
        "dusk dark: 190C07 23130D 2B1912 332018 3E281F 2B1912 301D16 462E24 FAEDE6 B5A8A2 998C86 6D605A",
        "dusk light: F2DFD4 FEF7F2 F7E6DC F2DFD4 EDD8CC FFFCFA EFDBCF E1C8BB 2E1810 68544C 6F5D56 AE9D94",
        "sakura dark: 190A11 231119 2B1720 331D27 3E2530 2B1720 301B24 462B37 FAECF1 B5A7AD 998B91 6D5E64",
        "sakura light: F2DEE6 FEF7FA F7E5ED F2DEE6 EDD6E0 FFFCFD EFD9E2 E2C6D1 2D1620 67525B 6E5C63 AE9CA3",
        "velvet dark: 120C21 1A132A 201932 261F3B 2F2745 201932 241D37 352C4D F0EDFB ACA8B8 918C9D 656072",
        "velvet light: E4DFF3 F9F7FE EAE6F8 E4DFF3 DDD8EF FCFCFF E0DBF1 CFC8E5 1F1A33 5A556C 625E71 A29DB0",
    )

    private val tones = listOf(Tone.Dark, Tone.Light)

    @Test
    fun palettesMatchDesktop() {
        assertEquals(24, Palettes.table.size)
        assertEquals(24, desktop.size)
        assertEquals(12, Family.entries.size)
        for (family in Family.entries) {
            for (tone in tones) {
                val label = "${family.key} ${tone.name.lowercase()}"
                val line = desktop.first { it.startsWith("$label:") }
                val expected = line.substringAfter(": ").split(" ").map { it.toInt(16) }
                assertEquals(12, expected.size, label)
                assertEquals(expected, family.colors(tone).toList(), label)
            }
        }
    }

    @Test
    fun classicDarkMatchesDesign() {
        val c = Family.Classic.colors(Tone.Dark)
        assertEquals(0x000000, c.bg)
        assertEquals(0x0F0F11, c.surface1)
        assertEquals(0x19191C, c.surface2)
        assertEquals(0x232327, c.surface3)
        assertEquals(0x2F2F34, c.surface4)
        assertEquals(0x1B1B1F, c.popover)
        assertEquals(0xF4F4F5, c.textPrimary)
        assertEquals(0xACACB2, c.textSecondary)
        assertEquals(0x8C8C93, c.textTertiary)
    }

    @Test
    fun familyKeysAndTitles() {
        val titles = listOf(
            "Классика", "Графит", "Кофе", "Сланец", "Полночь", "Океан",
            "Лес", "Матча", "Янтарь", "Закат", "Сакура", "Бархат",
        )
        assertEquals(titles, Family.entries.map { it.title })
        for (family in Family.entries) assertEquals(family, Family.fromKey(family.key))
        assertEquals(Family.Midnight, Family.fromKey("  MIDNIGHT "))
        // Неизвестная и пустая тема — «Классика».
        assertEquals(Family.Classic, Family.fromKey("полночь"))
        assertEquals(Family.Classic, Family.fromKey(""))
        assertEquals(Family.Classic, Family.fromKey(null))
        assertEquals(Family.Classic, Family.fromKey("mid night"))
    }

    @Test
    fun themeModeKeysAndTone() {
        assertEquals(listOf("dark", "light", "system"), ThemeMode.entries.map { it.key })
        assertEquals(listOf("Тёмная", "Светлая", "Как в системе"), ThemeMode.entries.map { it.title })
        for (mode in ThemeMode.entries) assertEquals(mode, ThemeMode.fromKey(mode.key))
        assertEquals(ThemeMode.System, ThemeMode.fromKey(" System "))
        // Непонятное значение — тёмная.
        assertEquals(ThemeMode.Dark, ThemeMode.fromKey("5"))
        assertEquals(ThemeMode.Dark, ThemeMode.fromKey(null))
        assertEquals(Tone.Dark, ThemeMode.Dark.tone(systemDark = false))
        assertEquals(Tone.Light, ThemeMode.Light.tone(systemDark = true))
        assertEquals(Tone.Light, ThemeMode.System.tone(systemDark = false))
        assertEquals(Tone.Dark, ThemeMode.System.tone(systemDark = true))
    }

    /** База, остров и подсвеченная строка: на них лежат все подписи окна. */
    private fun grounds(c: PlColors) = listOf(c.bg, c.surface1, c.surface2)

    @Test
    fun palettesAreReadable() {
        for (family in Family.entries) {
            for (tone in tones) {
                val c = family.colors(tone)
                val name = "${family.key}/$tone"
                for (ground in grounds(c) + c.popover) {
                    assertTrue(ThemeMath.contrast(c.textPrimary, ground) >= 7.0, "$name: primary")
                    assertTrue(ThemeMath.contrast(c.textSecondary, ground) >= 4.5, "$name: secondary")
                    assertTrue(ThemeMath.contrast(c.textTertiary, ground) >= 4.5, "$name: tertiary")
                }
                val bg = ThemeMath.luminance(c.bg)
                val text = ThemeMath.luminance(c.textPrimary)
                if (tone == Tone.Light) assertTrue(bg > text, "$name: светлый тон") else assertTrue(bg < text, "$name: тёмный тон")
            }
        }
    }

    @Test
    fun errorsAreReadableOnEveryPalette() {
        for (family in Family.entries) {
            for (tone in tones) {
                val c = family.colors(tone)
                val name = "${family.key}/$tone"
                val error = if (tone == Tone.Dark) 0xFF7A7A else 0xAE2019
                val growth = if (tone == Tone.Dark) 0x4CD07D else 0x198F4A
                for (ground in grounds(c) + c.popover) {
                    assertTrue(ThemeMath.contrast(error, ground) >= 4.5, "$name: текст ошибки")
                }
                // Кнопка «Выйти» лежит на карточке, «Сбросить» — в диалоге.
                for (ground in listOf(c.surface2, c.popover)) {
                    val button = ThemeMath.mix(ground, error, 0.12)
                    assertTrue(ThemeMath.contrast(error, button) >= 4.5, "$name: кнопка")
                }
                for (ground in listOf(c.surface1, c.surface2)) {
                    assertTrue(ThemeMath.contrast(growth, ground) >= 3.0, "$name: рост")
                }
            }
        }
    }

    @Test
    fun islandsDifferFromBase() {
        for (family in Family.entries) {
            for (tone in tones) {
                val c = family.colors(tone)
                val name = "${family.key}/$tone"
                // Остров светлее базы в обоих тонах, подсвеченная строка видна на нём.
                assertTrue(ThemeMath.luminance(c.surface1) > ThemeMath.luminance(c.bg), "$name: остров и база")
                assertNotEquals(c.surface1, c.surface2, "$name: строка и остров")
                assertNotEquals(c.surface2, c.surface3, "$name: нажатие и строка")
            }
        }
    }

    @Test
    fun contrastMath() {
        assertEquals(21.0, ThemeMath.contrast(0x000000, 0xFFFFFF), 1e-9)
        assertEquals(1.0, ThemeMath.contrast(0x123456, 0x123456), 1e-9)
        assertEquals(0x808080, ThemeMath.mix(0x000000, 0xFFFFFF, 0.5))
        assertEquals(0xFFFFFF, ThemeMath.mix(0x000000, 0xFFFFFF, 2.0))
        assertEquals(0x000000, ThemeMath.mix(0x000000, 0xFFFFFF, -1.0))
        assertEquals(0x000000, ThemeMath.mix(0x000000, 0xFFFFFF, Double.NaN))
    }

    @Test
    fun accentKeysAndColors() {
        assertEquals(
            listOf("red", "orange", "yellow", "green", "teal", "blue", "violet", "pink"),
            Accent.entries.map { it.key },
        )
        assertEquals(0xFFC53D, Accent.Yellow.rgb)
        assertEquals(0x3CCB7F, Accent.Green.rgb)
        assertEquals(0xFF4F9A, Accent.Pink.rgb)
        assertEquals("Жёлтый", Accent.Yellow.title)
        assertEquals("Зелёный", Accent.Green.title)
        assertEquals("Розовый", Accent.Pink.title)
        for (accent in Accent.entries) assertEquals(accent, Accent.fromKey(accent.key))
        assertEquals(Accent.Red, Accent.fromKey("фиолетовый"))
        assertEquals(Accent.Red, Accent.fromKey(null))
        assertEquals(Accent.Red, Accent.fromKey(" RED "))
    }

    @Test
    fun accentsAreLegibleOnEveryPalette() {
        val colors = Accent.entries.map { it.rgb } +
            listOf(0x000000, 0xFFFFFF, 0x777777, 0x101010, 0x1A1033, 0x808080, 0xFFFF00)
        for (rgb in colors) {
            for (family in Family.entries) {
                for (tone in tones) {
                    val c = family.colors(tone)
                    val shades = AccentShades.of(rgb, c)
                    val name = "${family.key}/$tone/${rgb.toString(16)}"
                    for (ground in grounds(c)) {
                        assertTrue(ThemeMath.contrast(shades.mark, ground) >= 3.0, "$name: значок")
                        assertTrue(ThemeMath.contrast(shades.text, ground) >= 4.5, "$name: текст")
                    }
                    for (fill in listOf(shades.fill, shades.pressed)) {
                        assertTrue(ThemeMath.contrast(shades.onFill, fill) >= 4.5, "$name: кнопка")
                    }
                }
            }
        }
        // Красный на «Классике» и так читается: цвет не меняется.
        val classic = AccentShades.of(Accent.Red.rgb, Family.Classic.colors(Tone.Dark))
        assertEquals(Accent.Red.rgb, classic.mark)
        assertEquals(0xFFFFFF, classic.onFill)
    }

    @Test
    fun fillCaptionFollowsBrightness() {
        // Светлая заливка остаётся как есть, подпись тёмная.
        assertEquals(0xFFC53D to ThemeMath.DARK_CAPTION, ThemeMath.fillOf(0xFFC53D))
        // Тёмная уже читается под белой подписью.
        assertEquals(0x101010 to 0xFFFFFF, ThemeMath.fillOf(0x101010))
    }

    @Test
    fun legibleColorFallsBackToTheEdge() {
        // Нужного контраста цветом не добиться: остаётся край шкалы.
        assertEquals(0x000000, ThemeMath.legibleOn(0x808080, 0x808080, 21.0))
        assertEquals(0xFFFFFF, ThemeMath.legibleOn(0x202020, 0x000000, 21.0))
        // И так подходит: ничего не подмешивается.
        assertEquals(0xFFFFFF, ThemeMath.legibleOn(0xFFFFFF, 0x000000, 4.5))
    }

    @Test
    fun schemeRolesFollowTone() {
        val dark = PlScheme(Tone.Dark, Family.Classic.colors(Tone.Dark), Accent.Red.rgb)
        assertEquals(Color(0xFFFF7A7A), dark.error)
        assertEquals(Color(0xFFFF7A7A).copy(alpha = 0.12f), dark.errorSoft)
        assertEquals(Color(0xFF4CD07D), dark.growth)
        assertEquals(Color(0xB8000000), dark.scrim)
        assertEquals(dark.surface2, dark.baseSelected)
        assertEquals(dark.text.copy(alpha = 0.07f), dark.tint(0.07f))
        assertEquals(0.5f, dark.shadowAlpha(0.5f))
        val light = PlScheme(Tone.Light, Family.Classic.colors(Tone.Light), Accent.Red.rgb)
        assertEquals(Color(0xFFAE2019), light.error)
        assertEquals(Color(0xFFAE2019).copy(alpha = 0.12f), light.errorSoft)
        assertEquals(Color(0xFF198F4A), light.growth)
        assertEquals(light.surface1, light.baseSelected)
        assertEquals(0.25f, light.shadowAlpha(0.5f))
        assertNotEquals(dark.bg, light.bg)
    }

    @Test
    fun railShareSurvivesBrokenDuration() {
        assertEquals(0f, cleanShare(Float.NaN))
        assertEquals(0f, cleanShare(Float.POSITIVE_INFINITY))
        assertEquals(0f, cleanShare(-0.5f))
        assertEquals(1f, cleanShare(1.5f))
        assertEquals(0.25f, cleanShare(0.25f))
    }

    @Test
    fun timeBubbleStaysInsideRail() {
        assertEquals(80f, bubbleLeft(point = 100f, width = 40f, railWidth = 300f))
        assertEquals(0f, bubbleLeft(point = 5f, width = 40f, railWidth = 300f))
        assertEquals(260f, bubbleLeft(point = 300f, width = 40f, railWidth = 300f))
        // Подпись шире дорожки и битая точка.
        assertEquals(0f, bubbleLeft(point = 10f, width = 40f, railWidth = 30f))
        assertEquals(0f, bubbleLeft(point = Float.NaN, width = 40f, railWidth = 300f))
    }
}
