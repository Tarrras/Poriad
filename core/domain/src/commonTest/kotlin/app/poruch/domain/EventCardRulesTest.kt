package app.poruch.domain

import kotlin.test.*

class EventCardRulesTest {
    private fun event(
        description: String = "", title: String = "Сороміцько", address: String = "", blurb: String? = null, pitch: String? = null,
        category: EventCategory = EventCategory.COMEDY, city: String = "Київ"
    ) = Event(
        id = "e", title = title, description = description, category = category, city = city, address = address,
        startsAt = "2026-12-22T17:00:00Z", endsAt = "2026-12-22T19:00:00Z", timeZone = "Europe/Kyiv", status = EventStatus.PUBLISHED,
        latitude = 50.0, longitude = 30.0, listing = Listing("Concert.ua"), blurb = blurb, pitch = pitch
    )

    @Test fun leadIsOurLineThenTheFirstSentenceOfTheDescription() {
        assertEquals("Стендап про стосунки", EventCardRules.lead(event("Опис.", blurb = "Стендап про стосунки")))
        assertEquals(
            "Історик розповість про різдвяну страву ім. Шевченка",
            EventCardRules.lead(event("Історик розповість про різдвяну страву ім. Шевченка. Потім скуштуємо."))
        )
        assertNull(EventCardRules.lead(event("слово ".repeat(40))), "довге великим не читається")
        assertNull(EventCardRules.lead(event()))
    }

    @Test fun aDescriptionThatOnlyRepeatsTheTitleIsNoLead() {
        val copy = "Сороміцько! — стендап, 22 грудня о 19:00, Будинок Кіно, Київ."
        assertNull(EventCardRules.lead(event(copy, title = "Сороміцько!")))
        assertEquals(copy, EventCardRules.snippet(event(copy, title = "Сороміцько!")), "іншого тексту нема")
        assertNull(EventCardRules.snippet(event(copy, title = "Сороміцько!", blurb = "Казка")))
        assertEquals("Вечір відвертих історій", EventCardRules.lead(event(copy, title = "Сороміцько!", pitch = "Вечір відвертих історій.")))
    }

    @Test fun everyDescriptionStartsOnTheCard() {
        val text = "Лялькова казка на сорок хвилин. Після вистави діти малюють."
        assertEquals(text, EventCardRules.snippet(event(text, blurb = "Казка")))
        assertEquals("Після вистави діти малюють.", EventCardRules.snippet(event(text)), "перше речення вже велике")
        assertNull(EventCardRules.snippet(event("Лялькова казка на сорок хвилин.")))
        val long = event("слово ".repeat(40))
        assertEquals(long.displayDescription, EventCardRules.snippet(long))
        assertNull(EventCardRules.snippet(event()))
    }

    @Test fun streetDropsTheVenueAndTheCity() {
        fun street(address: String) = EventCardRules.street(event(address = address))
        assertEquals("Саксаганського, 6", street("Будинок Кіно, вул. Саксаганського, 6, Київ"))
        assertEquals("Мала Житомирська, 17", street("MODI Art and Wine Gallery, Мала Житомирська, 17, Київ"))
        assertEquals("Андріївський узвіз, 20-Б", street("Театр на Подолі, Андріївський узвіз, 20-Б, Київ"))
        assertEquals("пр-т Академіка Глушкова, 1", street("ВДНГ, павільйон 1, пр-т Академіка Глушкова, 1, Київ"))
        assertEquals("Грушевського 30/1", street("Будинок офіцерів, вул.Грушевського 30/1, Київ"))
        assertEquals("Ярославська, 12", street("вул. Ярославська, 12"))
        assertNull(street("МЦКМ, Київ"))
        assertNull(street(""))
    }

    @Test fun anImportedEndIsAGuess() {
        val import = event()
        assertFalse(import.endKnown)
        assertTrue(import.copy(endsAt = "2026-12-30T17:00:00Z").endKnown, "виставка каже свій строк")
        assertTrue(import.copy(listing = Listing("Модi", byOrganizer = true)).endKnown)
        assertTrue(import.copy(listing = null, gathering = Gathering("o", "Оля", 10, 0, false)).endKnown)
    }

    @Test fun aboutLiftsOnlyAShortFirstParagraphWithoutLinks() {
        assertEquals(AboutText("Казка-шоу для родини.", "Тривалість — година."), EventCardRules.about(event("Казка-шоу для родини.\n\nТривалість — година.")))
        assertEquals(AboutText("Казка-шоу для родини.", ""), EventCardRules.about(event("Казка-шоу для родини.")))
        val long = event("слово ".repeat(40))
        assertEquals(AboutText(null, long.displayDescription), EventCardRules.about(long))
        assertNull(EventCardRules.about(event("Квитки: https://concert.ua/x\nРешта.")).lead)
        assertEquals(AboutText(null, ""), EventCardRules.about(event()))
    }

    @Test fun sessionsGroupByTheDayOfTheEventsOwnZone() {
        fun session(id: String, at: String) = EventSession(id, at, "Europe/Kyiv")
        val late = session("b", "2026-12-25T21:30:00Z")
        val days = EventCardRules.days(listOf(session("a", "2026-12-25T09:00:00Z"), late, session("c", "2026-12-25T22:30:00Z"), session("x", "?")))
        assertEquals(listOf(listOf("a", "b"), listOf("c"), listOf("x")), days.map { day -> day.map { it.id } })
    }

    @Test fun aVenuePageIsNotATicketShop() {
        val page = Listing("Сайт закладу", "https://m.example/a")
        assertTrue(page.fromVenueSite)
        assertFalse(page.copy(offers = listOf(Offer("Сайт закладу", "https://m.example/a", null, null, live = true), Offer("Karabas", "https://k.example/a", 200.0, false, live = true))).fromVenueSite, "квиток десь продають")
        assertFalse(page.copy(canonicalUrl = null).fromVenueSite)
        assertFalse(Listing("Karabas", "https://k.example/a").fromVenueSite)
    }
}
