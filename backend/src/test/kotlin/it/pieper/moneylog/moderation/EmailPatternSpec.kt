package it.pieper.moneylog.moderation

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class EmailPatternSpec : FunSpec({
    test("wildcards stand for any characters or for one, and capitals do not matter") {
        EmailPattern.matches("*@spam.example", "Someone@SPAM.example") shouldBe true
        EmailPattern.matches("*@spam.example", "someone@spam.example.org") shouldBe false
        EmailPattern.matches("*@*.spam.example", "a@mail.spam.example") shouldBe true
        EmailPattern.matches("*@*.spam.example", "a@spam.example") shouldBe false
        EmailPattern.matches("user+*@gmail.com", "user+tag@gmail.com") shouldBe true
        EmailPattern.matches("user+*@gmail.com", "user@gmail.com") shouldBe false
        EmailPattern.matches("use?@example.com", "user@example.com") shouldBe true
        EmailPattern.matches("use?@example.com", "users@example.com") shouldBe false
        EmailPattern.matches("exact@example.com", "exact@example.com") shouldBe true
    }

    test("a pattern with many wildcards still answers at once") {
        EmailPattern.matches("*a*a*a*a*a*a*a*a*a*a*@example.com", "a".repeat(200) + "@example.org") shouldBe false
    }

    test("a pattern must name a concrete domain ending") {
        EmailPattern.normalized(" *@Spam.Example ") shouldBe "*@spam.example"
        EmailPattern.normalized("*@*.ru") shouldBe "*@*.ru"
        listOf("*", "*@*", "*@*.*", "*@gmail.*", "@example.com", "no-at.example.com", "a b@example.com", "a@b@example.com", "*@example").forEach {
            shouldThrow<IllegalArgumentException> { EmailPattern.normalized(it) }
        }
    }
})
