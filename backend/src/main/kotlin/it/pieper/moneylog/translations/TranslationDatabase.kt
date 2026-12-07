package it.pieper.moneylog.translations

import it.pieper.moneylog.ENGLISH
import it.pieper.moneylog.jooq.tables.references.USERS
import org.jooq.DSLContext
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.JsonNodeFactory

/**
 * The names a language gives the values the administrators keep in the database, as one file,
 * `i18n/database.<language>.json`. MoneyLog keeps no such values yet, so the file is an empty
 * object; values with names of their own add their part of it here.
 */
@Service
class TranslationDatabase(private val dsl: DSLContext) {
    private val json = JsonMapper.builder().build()

    /** The file of [language]'s names, as the database has them now. */
    fun export(@Suppress("UNUSED_PARAMETER") language: String): ByteArray =
        json.writerWithDefaultPrettyPrinter().writeValueAsBytes(JsonNodeFactory.instance.objectNode())

    /** Gives the values [language]'s names from [content], a file as [export] writes it; how many changed. */
    @Transactional
    fun apply(@Suppress("UNUSED_PARAMETER") language: String, content: ByteArray): Int {
        require(json.readTree(content).isObject) { "The file of the database's names is no JSON object." }
        return 0
    }

    /** Takes [language]'s names out of the database, and the language from the accounts that chose it. */
    @Transactional
    fun remove(language: String) {
        require(language != ENGLISH) { "English cannot be removed." }
        dsl.update(USERS).set(USERS.LANGUAGE, ENGLISH).where(USERS.LANGUAGE.eq(language)).execute()
    }
}
