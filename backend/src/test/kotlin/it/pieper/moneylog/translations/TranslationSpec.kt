package it.pieper.moneylog.translations

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.extensions.Extension
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import it.pieper.moneylog.MoneyLogApplication
import it.pieper.moneylog.Texts
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.jooq.tables.references.USERS
import it.pieper.moneylog.languages
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import tools.jackson.databind.json.JsonMapper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

@SpringBootTest(classes = [MoneyLogApplication::class])
@ActiveProfiles("test")
class TranslationSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var translations: TranslationService
    @Autowired private lateinit var folder: TranslationFolder
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var users: UserStore

    private val json = JsonMapper.builder().build()

    init {
        test("MoneyLog lays its own files into the folder, and one changed there keeps its change while MoneyLog's other keys stay") {
            val path = folder.file("i18n/texts.de.json")
            path.exists() shouldBe true
            folder.file("i18n/ui.de.json").exists() shouldBe true
            val before = path.readText()
            try {
                // Only one text left in the file, and that one changed.
                path.writeText("""{"mail.reason": "Grund: {reason}"}""")
                translations.reload()
                Texts.get("mail.reason", "de", "reason" to "Spam") shouldBe "Grund: Spam"
                Texts.get("mail.test.subject", "de") shouldBe "MoneyLog"
                translations.files().single { it.path == "i18n/texts.de.json" }.changed shouldBe true
            } finally {
                translations.delete("i18n/texts.de.json")
            }
            path.readText() shouldBe before
            Texts.get("mail.reason", "de", "reason" to "Spam") shouldBe "Begründung: Spam"
        }

        test("a new language is there for the administrator at once and for everyone once the folder is read anew, English where it lacks a text, and goes again") {
            val code = "fr"
            val user = users.create("francais${suffix()}", "fr${suffix()}@example.test", "correct horse battery staple").id
            translations.create(code)
            try {
                languages() shouldContain code
                translations.overview().languages.map { it.code } shouldContain code
                translations.languages().map { it.code } shouldNotContain code
                users.changeLanguage(user, code)
                json.readTree(translations.pageTexts(code)).size() shouldBe 0
                Texts.get("mail.reason", code, "reason" to "Spam") shouldBe "Reason: Spam"

                translations.save(code, "ui", mapOf("save" to "Enregistrer", "linkOutcome.LINKED" to "Lié à {provider}"))
                // Saving reads the folder anew as well, yet only reading it anew on purpose lets everyone choose the language.
                translations.languages().map { it.code } shouldNotContain code
                translations.reload()
                translations.languages().map { it.code } shouldContain code
                val page = json.readTree(translations.pageTexts(code))
                page.path("save").stringValue() shouldBe "Enregistrer"
                page.path("linkOutcome").path("LINKED").stringValue() shouldBe "Lié à {provider}"
                translations.entries(code, "ui").entries.single { it.key == "save" }.let {
                    it.english shouldBe "Save"
                    it.value shouldBe "Enregistrer"
                }

                json.readTree(translations.pageTexts("de", "translationAdmin")).path("save").isString shouldBe true
                json.readTree(translations.pageTexts("de", "termsAcceptance")).path("accept").stringValue() shouldBe "Zustimmen"
                translations.pageTexts(code, "flag") shouldBe null

                // The pages' texts are a file each, English until translated.
                folder.file("i18n/help.$code.md").exists() shouldBe true
                translations.page(code, "terms") shouldBe translations.page("en", "terms")

                // The database's names are a file of their own; MoneyLog keeps no such names yet.
                json.readTree(translations.read(TranslationService.databasePath(code))).size() shouldBe 0

                val exported = entries(translations.export(code))
                exported.keys shouldContain "i18n/ui.fr.json"
                exported.keys shouldContain "i18n/database.fr.json"
            } finally {
                translations.deleteLanguage(code)
            }
            languages() shouldNotContain code
            dsl.fetchValue(USERS.LANGUAGE, USERS.ID.eq(user)) shouldBe "en"
            folder.file("i18n/ui.fr.json").exists() shouldBe false
            folder.file("i18n/help.fr.md").exists() shouldBe false
        }

        test("a page's Markdown file is the folder's, whole, else MoneyLog's own, and null for an unknown language or page") {
            translations.page("de", "help")!! shouldStartWith "# Hilfe"
            translations.page("de", "nope") shouldBe null
            translations.page("xx", "help") shouldBe null
            val own = translations.page("de", "legal")
            translations.write("i18n/legal.de.md", "# Impressum\n".toByteArray())
            try {
                translations.page("de", "legal") shouldBe "# Impressum\n"
            } finally {
                translations.delete("i18n/legal.de.md")
            }
            translations.page("de", "legal") shouldBe own
        }

        test("a language MoneyLog brings cannot be deleted, nor one added twice, nor a file of another folder written") {
            shouldThrow<IllegalArgumentException> { translations.deleteLanguage("de") }
            shouldThrow<IllegalArgumentException> { translations.create("de") }
            shouldThrow<IllegalArgumentException> { translations.create("français") }
            shouldThrow<IllegalArgumentException> { translations.write("../config/moneylog.yml", "x".toByteArray()) }
            shouldThrow<IllegalArgumentException> { translations.write("i18n/texts.nl.json", "no json".toByteArray()) }
        }

        test("files put into the folder by hand count once the translations are reloaded") {
            val code = "nl"
            folder.file("i18n/ui.$code.json").writeText("""{"save": "Opslaan"}""")
            try {
                languages() shouldNotContain code
                translations.reload()
                languages() shouldContain code
                json.readTree(translations.pageTexts(code)).path("save").stringValue() shouldBe "Opslaan"
            } finally {
                translations.deleteLanguage(code)
            }
        }

        test("a ZIP of a language's files, also in a folder of its own, adds it at once, and one with a wrong file writes nothing") {
            val code = "it"
            val archive = zip(
                "moneylog-it/i18n/ui.$code.json" to """{"save": "Salva"}""",
                "moneylog-it/i18n/database.$code.json" to "{}",
                "__MACOSX/moneylog-it/i18n/._ui.$code.json" to "x",
            )
            try {
                translations.import(archive) shouldBe listOf("i18n/ui.$code.json", "i18n/database.$code.json")
                translations.languages().map { it.code } shouldContain code
                json.readTree(translations.pageTexts(code)).path("save").stringValue() shouldBe "Salva"
            } finally {
                translations.deleteLanguage(code)
            }

            shouldThrow<IllegalArgumentException> { translations.import(zip("i18n/ui.$code.json" to "{}", "../config/moneylog.yml" to "x")) }
            shouldThrow<IllegalArgumentException> { translations.import(zip("i18n/ui.$code.json" to "{}", "i18n/texts.$code.json" to "no json")) }
            shouldThrow<IllegalArgumentException> { translations.import("no zip".toByteArray()) }
            folder.file("i18n/ui.$code.json").exists() shouldBe false
        }
    }

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun entries(zip: ByteArray): Map<String, String> = ZipInputStream(ByteArrayInputStream(zip)).use { stream ->
        generateSequence { stream.nextEntry }.associate { it.name to stream.readBytes().toString(Charsets.UTF_8) }
    }

    private fun suffix() = UUID.randomUUID().toString().take(8)
}
