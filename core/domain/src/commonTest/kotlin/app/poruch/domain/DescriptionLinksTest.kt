package app.poruch.domain

import kotlin.test.*

class DescriptionLinksTest {
    private fun links(text: String) = DescriptionLinks.parts(text).mapNotNull { p -> p.url?.let { p.text to it } }

    @Test fun nickAtSentenceEndLeavesTheDot() {
        val text = "Разом з @catherine_ergeeva в @union_culture."
        assertEquals(
            listOf("@catherine_ergeeva" to "https://instagram.com/catherine_ergeeva", "@union_culture" to "https://instagram.com/union_culture"),
            links(text)
        )
        assertEquals(text, DescriptionLinks.parts(text).joinToString("") { it.text })
        assertEquals(".", DescriptionLinks.parts(text).last().text)
    }

    @Test fun nickKeepsInnerDots() = assertEquals(listOf("@hey.odesa" to "https://instagram.com/hey.odesa"), links("(@hey.odesa)"))

    @Test fun emailIsNotANick() {
        assertEquals(emptyList(), links("Пишіть на hello@poriad.app або тарас@ukr.net"))
        assertEquals(emptyList(), links("@ сама собачка, @. і @${"a".repeat(31)}"))
    }

    @Test fun webAddressesWithoutTrailingPunctuation() {
        assertEquals(
            listOf(
                "https://poriad.app/e/1?a=1&b=2" to "https://poriad.app/e/1?a=1&b=2",
                "Http://old.example.com/шлях" to "http://old.example.com/шлях",
            ),
            links("Реєстрація (https://poriad.app/e/1?a=1&b=2). Старий сайт: Http://old.example.com/шлях»,")
        )
    }

    @Test fun nickInsideUrlStaysPartOfUrl() =
        assertEquals(listOf("https://medium.com/@poriad" to "https://medium.com/@poriad"), links("https://medium.com/@poriad"))

    @Test fun otherSchemesAreText() = assertEquals(emptyList(), links("javascript:alert(1) ftp://x.org mailto:a@b.c"))

    @Test fun plainTextIsOnePart() {
        assertEquals(listOf(DescriptionPart("Рядок 1\nРядок 2")), DescriptionLinks.parts("Рядок 1\nРядок 2"))
        assertEquals(emptyList(), DescriptionLinks.parts(""))
    }
}
