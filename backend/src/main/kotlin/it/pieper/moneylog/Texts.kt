package it.pieper.moneylog

import it.pieper.moneylog.translations.TranslationFiles

/**
 * The texts the backend writes itself, such as emails and the name of a season, from
 * `i18n/texts.<language>.json` by key. A long text is given as a list of lines; `{name}` stands for
 * a value. A text a language lacks is taken from English.
 */
object Texts {
    private val texts = TranslationFiles.reloaded {
        languages().associateWith { language ->
            val entries = TranslationFiles.json("i18n/texts.$language.json")?.properties().orEmpty()
            entries.associate { (key, value) -> key to if (value.isArray) (0 until value.size()).joinToString("\n") { value[it].stringValue() } else value.stringValue() }
        }
    }

    /** The text [key] in [language], its `{name}`s replaced by [values]. */
    fun get(key: String, language: String, vararg values: Pair<String, Any?>): String {
        val texts = texts()
        val text = texts[language]?.get(key) ?: texts.getValue(ENGLISH)[key] ?: error("There is no text $key.")
        return values.fold(text) { result, (name, value) -> result.replace("{$name}", value.toString()) }
    }

    /** The keys [language] has texts for, to check a translation is complete. */
    internal fun keys(language: String): Set<String> = texts()[language].orEmpty().keys
}
