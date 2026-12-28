package app.poruch.domain

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaceCardTest {
    private fun card(link: String? = null) = PlaceCard(
        Place("p1", "Dynamica", "Одеса", "вул. Бугаївська, 35/1", 46.47, 30.7, 0), EventCategory.SPORT,
        "скеледром і падл", "Полазити без страховки.", "28 грудня турнір.", null, null, link, null, "2026-12-26"
    )

    @Test fun textIsFoundInEverythingTheCardTells() {
        for (text in listOf("ПАДЛ", " dyna", "страховк", "турнір")) assertTrue(card().matches(text), text)
        assertFalse(card().matches("Бугаївська"), "адресу не шукаємо")
    }

    @Test fun onlyInstagramItselfIsCalledInstagram() {
        assertTrue(card("https://www.instagram.com/x/").isInstagram)
        assertTrue(card("https://instagram.com/x").isInstagram)
        assertFalse(card("https://instagram.com.example.invalid/x").isInstagram)
        assertFalse(card("https://dynamica.od.ua/?from=https://instagram.com/").isInstagram)
        assertFalse(card(null).isInstagram)
    }
}
