package app.poruch.domain

import kotlin.test.*
import kotlin.time.Instant

class WallRulesTest {
    @Test fun normalizeKeepsOnlyWhatBricksCanSpell() {
        assertEquals("ПРИВІТ\nОДЕСО!", WallRules.normalize("привіт\nОдесо!!"), "six letters a line")
        assertEquals("ҐАНОК?", WallRules.normalize("«ґанок»?🙂"))
        assertEquals("ЖАК\nCAFE 1", WallRules.normalize("жёъыэак\r\ncafe 1"))
        assertEquals("РАЗ\nДВА", WallRules.normalize("раз\nдва\nтри"), "two lines at most")
        assertEquals("", WallRules.normalize("'/@"))
    }

    @Test fun typingIsNotFoughtBack() {
        assertEquals("Я ", WallRules.normalize("я "), "a space before the next word stays")
        assertEquals("МИ\n", WallRules.normalize("ми\n"), "the second line has just been started")
        val once = WallRules.normalize("Тут був Тарас\nі кава")
        assertEquals(once, WallRules.normalize(once))
    }

    @Test fun aLongLineWrapsByItself() {
        // Як друкує людина: літера за літерою, результат щоразу вертається в поле.
        fun typed(text: String) = text.fold("") { field, letter -> WallRules.normalize(field + letter) }
        assertEquals("ЗНОВ\nПОВЗ?", typed("знов повз?"))
        assertEquals("ПРИВІТ\nОДЕСО", typed("привіт, одесо"))
        assertEquals("КАВА Є\nТУТ", typed("кава є тут"))
        assertEquals("ПЕРЕХР\nЕСТЯ", typed("перехрестя"))
        assertEquals("ЗНОВАА\nПОВЗ", WallRules.normalize("ЗНОВААХ\nПОВЗ"), "a line the person broke is not rewrapped")
    }

    @Test fun readyMeansTheServerWillTakeIt() {
        assertTrue(WallRules.isReady("Я ТУТ"))
        assertTrue(WallRules.isReady("КАВА\nТУТ!"))
        assertTrue(WallRules.isReady("МИ\n"), "the server drops the empty line")
        for (text in listOf("", "  ", "\n", "привіт", "СІМЛІТЕ", "А\nБ\nВ", "А/Б")) assertFalse(WallRules.isReady(text), text)
    }

    @Test fun nearForgivesABadFix() {
        assertTrue(WallRules.isNear(meters = 150.0, accuracy = 0.0))
        assertFalse(WallRules.isNear(meters = 400.0, accuracy = 65.0))
        assertTrue(WallRules.isNear(meters = 2500.0, accuracy = 3000.0), "an approximate location never says «далеко»")
    }

    @Test fun aWallHasItsOwnLink() {
        val id = "0b9f1c2e-1111-4222-8333-0123456789ab"
        assertEquals("https://poriad.app/w/$id", WallLinks.url(id))
        for (link in listOf(WallLinks.url(id), "https://www.poriad.app/w/${id.uppercase()}/?utm_source=telegram", "poriad-dev://wall/$id"))
            assertEquals(id, WallLinks.wallId(link), link)
        for (link in listOf("https://poriad.app/e/$id", "https://poriad.app/w/x", "https://evil.app/w/$id", "poriad://event/$id"))
            assertNull(WallLinks.wallId(link), link)
        assertNull(EventLinks.eventId(WallLinks.url(id)))
    }

    @Test fun hoursLeftRoundUp() {
        val end = "2026-12-24T12:00:00.123456+00:00"
        fun at(iso: String) = WallRules.hoursLeft(end, Instant.parse(iso).toEpochMilliseconds())
        assertEquals(24, at("2026-12-23T12:00:00.123Z"))
        assertEquals(1, at("2026-12-24T11:59:59Z"))
        assertEquals(2, at("2026-12-24T11:00:00Z"))
        assertEquals(0, at("2026-12-24T12:00:01Z"))
        assertEquals(0, WallRules.hoursLeft("колись", 0))
    }
}
