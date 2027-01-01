package ru.plastinka.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Занятия волны: тела ответов те же, что в тестах десктопа (`src/api/wave_settings.rs`). */
class WaveActivitiesTest {
    private fun parse(body: String) = WaveSettings.parseActivities(Json.parseToJsonElement(body) as JsonObject)

    @Test
    fun activitiesAreParsedSoftly() {
        val body = """{"result":{"blocks":[
            {"type":"contexts","items":[
                {"id":{"type":"activity","tag":"work-background"},"name":"Работа"},
                {"id":{"type":"mood","tag":"winter"},"name":"Зимнее"},
                {"id":{"type":"activity","tag":"workout"},"name":"  Тренировка "},
                {"id":{"type":"activity","tag":"workout"},"name":"Повтор"},
                {"id":{"type":"activity","tag":"bad tag"},"name":"Плохой"},
                {"id":{"type":"activity","tag":"noname"}},
                {"нет":"станции"},
                "мусор"
            ]},
            {"type":"без списка"},
            {"type":"contexts","items":[
                {"id":{"type":"activity","tag":"sleep"},"name":"Сон"}
            ]}
        ]}}"""
        assertEquals(
            listOf(
                WaveActivity("work-background", "Работа"),
                WaveActivity("workout", "Тренировка"),
                WaveActivity("sleep", "Сон"),
            ),
            parse(body),
        )
    }

    @Test
    fun wrongShapeIsNotAnEmptyList() {
        assertNull(parse("""{"result":[]}"""))
        assertNull(parse("""{"result":{}}"""))
        assertNull(parse("{}"))
        assertEquals(emptyList<WaveActivity>(), parse("""{"result":{"blocks":[]}}"""))
    }

    @Test
    fun listIsLimited() {
        val items = (1..70).joinToString(",") { """{"id":{"type":"activity","tag":"t$it"},"name":"n$it"}""" }
        val list = parse("""{"result":{"blocks":[{"items":[$items]}]}}""")
        assertEquals(60, list?.size)
        assertEquals("t1", list?.first()?.tag)
    }
}
