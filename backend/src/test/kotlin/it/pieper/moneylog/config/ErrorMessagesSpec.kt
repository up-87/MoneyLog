package it.pieper.moneylog.config

import io.kotest.core.spec.style.FunSpec
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.io.path.extension
import kotlin.io.path.readText

class ErrorMessagesSpec : FunSpec({
    val messages = ErrorMessages()

    test("translates fixed and parameterized messages, preferring the most specific template") {
        messages.translate("User was not found.", Locale.GERMAN) shouldBe "Dieser Benutzer wurde nicht gefunden."
        messages.translate("Username must be between 3 and 50 characters.", Locale.GERMAN) shouldBe
            "Der Benutzername muss 3 bis 50 Zeichen lang sein."
        messages.translate("Password update failed.", Locale.GERMAN) shouldBe "Das Passwort konnte nicht geändert werden."
        messages.translate("Registration failed.", Locale.GERMAN) shouldBe "Die Registrierung ist fehlgeschlagen."
        messages.translate("Entry was not found.", Locale.GERMAN) shouldBe "Diesen Eintrag gibt es nicht."
        messages.translate("Enter a valid IANA time zone.", Locale.GERMAN) shouldBe
            "Bitte gib eine gültige IANA-Zeitzone an."
        messages.translate("User was not found.", Locale.ENGLISH) shouldBe "User was not found."
        messages.translate("Something nobody wrote.", Locale.GERMAN) shouldBe "Something nobody wrote."
    }

    test("every user-facing backend message has a translation in every language MoneyLog speaks") {
        val messages = Files.walk(Path.of("src/main/kotlin")).use { paths ->
            paths.filter { it.extension == "kt" }.toList()
                .flatMap { stringLiterals(it.readText()) }
                .filter(::isMessage)
                .filterNot(NOT_SHOWN_TO_USERS::contains)
                .distinct()
        }
        ErrorMessages.supportedLanguages().shouldNotBeEmpty()
        for (language in ErrorMessages.supportedLanguages()) {
            val translated = JsonMapper.builder().build()
                .readValue(ErrorMessagesSpec::class.java.getResourceAsStream("/i18n/errors.$language.json"), Map::class.java).keys
            withClue(language) { messages.filterNot(translated::contains).shouldBeEmpty() }
        }
    }
})

/** Messages that are only logged, never shown as an error. */
private val NOT_SHOWN_TO_USERS = setOf(
    "Authenticated token has no subject.",
    "There is no text {0}.",
    "The email for a new password could not be sent.",
    "The email with a new confirmation code could not be sent.",
    "A confirmation email could not be sent.",
    "Set the administrator password and email address from moneylog.setup.",
    "Delivering to {} failed.",
    "Taking event {} ({}) from {} failed.",
    "{} refuses the events ({}); are the key and the clocks the same in both? {} events wait.",
)

private val SQL = Regex("\\b(SELECT|DELETE|UPDATE|INSERT|AND|LIKE|FROM)\\b")

private fun isMessage(text: String) =
    (text.firstOrNull()?.isUpperCase() == true || text.startsWith("{0} ")) && (text.endsWith('.') || text.endsWith(')')) &&
        ' ' in text && text.length > 8 && !SQL.containsMatchIn(text)

/** Single-line string literals of a Kotlin file, with `$x` and `${…}` replaced by `{0}`, `{1}`, … */
private fun stringLiterals(source: String): List<String> {
    val result = mutableListOf<String>()
    var i = 0
    fun skipPast(token: String) { i = source.indexOf(token, i).let { if (it < 0) source.length else it + token.length } }
    while (i < source.length) {
        when {
            source.startsWith("//", i) -> skipPast("\n")
            source.startsWith("/*", i) -> { i += 2; skipPast("*/") }
            source.startsWith("\"\"\"", i) -> { i += 3; skipPast("\"\"\"") }
            source[i] == '\'' -> i += if (source[i + 1] == '\\') 4 else 3
            source[i] != '"' -> i++
            else -> {
                i++
                val text = StringBuilder()
                var placeholders = 0
                while (i < source.length && source[i] != '"') {
                    when {
                        source[i] == '\\' -> { text.append(source[i + 1]); i += 2 }
                        source.startsWith("\${", i) -> {
                            var depth = 1
                            i += 2
                            while (depth > 0) {
                                if (source[i] == '"') { i++; while (source[i] != '"') i += if (source[i] == '\\') 2 else 1 }
                                if (source[i] == '{') depth++
                                if (source[i] == '}') depth--
                                i++
                            }
                            text.append("{${placeholders++}}")
                        }
                        source[i] == '$' && (source[i + 1].isLetter() || source[i + 1] == '_') -> {
                            i++
                            while (source[i].isLetterOrDigit() || source[i] == '_') i++
                            text.append("{${placeholders++}}")
                        }
                        else -> text.append(source[i++])
                    }
                }
                i++
                result += text.toString()
            }
        }
    }
    return result
}
