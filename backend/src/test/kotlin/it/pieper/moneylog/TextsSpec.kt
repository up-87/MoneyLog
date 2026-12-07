package it.pieper.moneylog

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe

class TextsSpec : FunSpec({
    test("MoneyLog speaks the languages it has texts for, English first") {
        languages().first() shouldBe ENGLISH
        languages() shouldContain "de"
        spokenLanguage("de") shouldBe "de"
        spokenLanguage("xx") shouldBe ENGLISH
    }

    test("every language has every text, with the values English names") {
        val english = Texts.keys(ENGLISH)
        for (language in languages() - ENGLISH) {
            withClue(language) {
                (english - Texts.keys(language)) shouldBe emptySet()
                (Texts.keys(language) - english) shouldBe emptySet()
                for (key in english) {
                    val values = { text: String -> Regex("""\{(\w+)}""").findAll(text).map { it.value }.toSet() }
                    withClue(key) { values(Texts.get(key, language)) shouldBe values(Texts.get(key, ENGLISH)) }
                }
            }
        }
    }

    test("a text fills in its values, and a language without its own takes the English one") {
        Texts.get("mail.reason", "de", "reason" to "Spam") shouldBe "Begründung: Spam"
        Texts.get("mail.reason", "xx", "reason" to "Spam") shouldBe "Reason: Spam"
    }
})
