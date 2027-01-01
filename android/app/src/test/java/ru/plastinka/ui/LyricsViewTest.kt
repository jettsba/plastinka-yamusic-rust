package ru.plastinka.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.plastinka.data.LyricLine
import ru.plastinka.data.Lyrics
import ru.plastinka.data.LyricsSource

/** Вид текста песни и группы строк меню трека. */
class LyricsViewTest {

    @Test
    fun lineFadesWithDistance() {
        val shares = (0..6).map { lineShare(it, free = false) }
        assertEquals(listOf(1f, 0.66f, 0.54f, 0.43f, 0.37f, 0.37f, 0.37f), shares)
    }

    @Test
    fun whileScrollingOnlyActiveLineStandsOut() {
        val shares = (0..4).map { lineShare(it, free = true) }
        assertEquals(listOf(1f, 0.72f, 0.72f, 0.72f, 0.72f), shares)
    }

    @Test
    fun beforeSingingTheFirstLineIsNearest() {
        assertEquals(1, lineDistance(0, -1))
        assertEquals(3, lineDistance(2, -1))
        assertEquals(0, lineDistance(5, 5))
        assertEquals(2, lineDistance(3, 5))
        assertEquals(2, lineDistance(7, 5))
    }

    @Test
    fun sourceLabelTellsSyncAndSource() {
        val synced = Lyrics(LyricsSource.Yandex, listOf(LyricLine(0, "строка")), null)
        val plain = Lyrics(LyricsSource.LrcLib, null, "строка")
        assertEquals("Синхронный текст · Яндекс", lyricsSourceLabel(synced))
        assertEquals("Текст · LRCLib", lyricsSourceLabel(plain))
    }

    @Test
    fun menuGroupsAreSeparatedAsOnDesktop() {
        assertFalse(startsMenuGroup(null, MenuAction.PlayNext))
        assertFalse(startsMenuGroup(MenuAction.PlayNext, MenuAction.About))
        assertTrue(startsMenuGroup(MenuAction.About, MenuAction.ReplaceWith))
        assertFalse(startsMenuGroup(MenuAction.ReplaceWith, MenuAction.PickFile))
        assertTrue(startsMenuGroup(MenuAction.ClearReplacement, MenuAction.Report))
        assertTrue(startsMenuGroup(MenuAction.About, MenuAction.Report))
    }
}
