package it.pieper.moneylog.translations

import it.pieper.moneylog.ENGLISH
import it.pieper.moneylog.languages as codes
import org.springframework.stereotype.Service
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.JsonNodeFactory
import tools.jackson.databind.node.ObjectNode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.io.path.fileSize
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.writeBytes

/** A language MoneyLog speaks, and whether it brings it itself, so it cannot be deleted. */
data class TranslationLanguage(val code: String, val bundled: Boolean, val flag: Boolean)

/**
 * A file of the translations: [bundled] where MoneyLog brings it, [inVolume] where the folder has it,
 * [changed] where the folder's differs from MoneyLog's own. The database's names of a language are
 * a file as well, made from the database when read and taken in when written.
 */
data class TranslationFile(
    val path: String,
    val language: String?,
    val bundled: Boolean,
    val inVolume: Boolean,
    val changed: Boolean,
    val database: Boolean,
    val size: Long?,
    val modified: Instant?,
)

data class TranslationOverview(val folder: String, val languages: List<TranslationLanguage>, val files: List<TranslationFile>)

/** The paths an archive wrote, and the translations after it. */
data class TranslationImport(val written: List<String>, val overview: TranslationOverview)

/** A text to translate: the English one, MoneyLog's own in the language, and the one in use. */
data class TranslationEntry(val key: String, val english: String, val bundled: String?, val value: String?)

/** The texts of a language, by [TranslationService.EDITABLE] file. */
data class TranslationEntries(val language: String, val file: String, val entries: List<TranslationEntry>)

data class SaveTranslationEntries(val entries: Map<String, String?> = emptyMap())

data class CreateLanguageRequest(val code: String = "")

/**
 * Looks after the translations for the administrator: the texts of a language to change one by one,
 * the files of the translations folder to read, replace or delete, a new language and taking it out
 * again, and a language's files, the database's names among them, as one archive.
 */
@Service
class TranslationService(private val folder: TranslationFolder, private val database: TranslationDatabase) {
    private val json = JsonMapper.builder().build()

    /** For the administrator, the languages being prepared among them. */
    fun overview(): TranslationOverview = TranslationOverview(folder.path, spoken(), files())

    /** The languages, kept until the translations are reloaded, as every page asks for them. */
    private val spoken = TranslationFiles.reloaded {
        codes().map { code -> TranslationLanguage(code, TranslationFiles.isBundled(code), TranslationFiles.bytes(flagPath(code)) != null) }
    }

    /**
     * The languages added here, for the administrator only until the translations folder is read anew
     * or MoneyLog starts again; one that comes in by upload is there for everyone at once.
     */
    private val preparing = ConcurrentHashMap.newKeySet<String>()

    /** The languages everyone may choose, without those still being prepared. */
    fun languages(): List<TranslationLanguage> = spoken().filterNot { it.code in preparing }

    /** Each language's texts of the pages as JSON, by file, made once until the translations are reloaded. */
    private val pageTexts = TranslationFiles.reloaded { java.util.concurrent.ConcurrentHashMap<String, ByteArray>() }

    /**
     * The texts of the pages in [language], MoneyLog's own with the folder's over them: those of every
     * page, or [part] of them only some pages need, e.g. `termsAcceptance`; null where it is none MoneyLog speaks.
     */
    fun pageTexts(language: String, part: String = "ui"): ByteArray? {
        if (language !in codes() || part !in PAGE_FILES) return null
        return pageTexts().computeIfAbsent("$part.$language") { json.writeValueAsBytes(TranslationFiles.json("i18n/$it.json") ?: JsonNodeFactory.instance.objectNode()) }
    }

    /**
     * The Markdown text of [page] in [language]: the folder's file whole, else MoneyLog's own; a
     * [SHARED_PAGES] page always LogLib's. Null for a language or page MoneyLog lacks, or none.
     */
    fun page(language: String, page: String): String? {
        if (language !in codes() || page !in PAGES) return null
        val path = "i18n/$page.$language.md"
        return if (page in SHARED_PAGES) TranslationFiles.bundledBytes(path)?.toString(Charsets.UTF_8) else TranslationFiles.text(path)
    }

    /** The flag of [language], where the translations have one. */
    fun flag(language: String): ByteArray? = language.takeIf { it in codes() }?.let { TranslationFiles.bytes(flagPath(it)) }

    /** Reads the translations folder anew, e.g. after files were put there by hand, and lets everyone choose the languages being prepared. */
    fun reload() {
        preparing.clear()
        folder.reload()
    }

    fun files(): List<TranslationFile> {
        val real = TranslationFiles.paths().map { path ->
            val file = TranslationFiles.inVolume(path)
            val own = TranslationFiles.bundledBytes(path)
            TranslationFile(
                path, TranslationFiles.languageOf(path), own != null, file != null,
                changed = file != null && own != null && !Files.readAllBytes(file).contentEquals(own),
                database = false,
                size = file?.fileSize() ?: own?.size?.toLong(),
                modified = file?.getLastModifiedTime()?.toInstant(),
            )
        }.filterNot { it.path.substringAfterLast('/').startsWith(TranslationFolder.DATABASE_PREFIX) }
        val names = codes().map { code -> TranslationFile(databasePath(code), code, false, false, false, true, null, null) }
        return (real + names).sortedBy { it.path }
    }

    /** The content of [path]: the database's names made now, otherwise the folder's or MoneyLog's own. */
    fun read(path: String): ByteArray {
        val checked = checked(path)
        databaseLanguage(checked)?.let { return database.export(it) }
        return TranslationFiles.bytes(checked) ?: throw NoSuchElementException("There is no translation file $checked.")
    }

    /** Writes [content] to [path] in the folder; the database's names are taken into the database as well. */
    fun write(path: String, content: ByteArray) {
        val checked = checked(path)
        require(!isShared(checked)) { "The legal notice is the same in every Log app and changes in LogLib only." }
        requireValid(content, checked.endsWith(".json"))
        store(checked, content)
        folder.reload()
    }

    /** Whether [path] is a page of [SHARED_PAGES], LogLib's. */
    private fun isShared(path: String) = SHARED_PAGES.any { path.startsWith("i18n/$it.") }

    /**
     * Writes each file of [zip], e.g. as [export] makes it, to the folder; the paths written. Entries are
     * named like `i18n/ui.fr.json`, also below a folder of their own. Nothing is written unless all are fine.
     */
    fun import(zip: ByteArray): List<String> {
        val files = linkedMapOf<String, ByteArray>()
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(zip)).use { stream ->
                generateSequence { stream.nextEntry }.filterNot { it.isDirectory }.forEach { entry ->
                    val name = entry.name.replace('\\', '/')
                    // What archivers add of their own, e.g. __MACOSX/ or .DS_Store, is no translation.
                    if ("__MACOSX" in name.split('/') || name.substringAfterLast('/').startsWith('.')) return@forEach
                    val path = checked(name.substring(FOLDER_START.find(name)?.range?.first ?: 0))
                    // An archive from before the legal notice was LogLib's may hold it; it stays LogLib's.
                    if (isShared(path)) return@forEach
                    val content = stream.readNBytes(MAX_FILE_BYTES + 1)
                    total += content.size
                    require(total <= MAX_IMPORT_BYTES && files.size < MAX_IMPORT_FILES) { "An archive of translations has at most 500 files and 20 MB." }
                    requireValid(content, path.endsWith(".json"))
                    files[path] = content
                }
            }
        } catch (_: ZipException) {
            throw IllegalArgumentException("The file is no valid ZIP archive.")
        }
        require(files.isNotEmpty()) { "The archive holds no translation files." }
        files.forEach { (path, content) -> store(path, content) }
        folder.reload()
        return files.keys.toList()
    }

    private fun requireValid(content: ByteArray, isJson: Boolean) {
        require(content.size <= MAX_FILE_BYTES) { "A translation file has at most 2 MB." }
        if (!isJson) return
        val parsed = try {
            json.readTree(content)
        } catch (_: Exception) {
            throw IllegalArgumentException("The file is no valid JSON.")
        }
        require(parsed.isObject) { "The file is no valid JSON." }
    }

    /** Writes [content] to [path] in the folder without reloading; the database's names are taken into the database as well. */
    private fun store(path: String, content: ByteArray) {
        databaseLanguage(path)?.let { language ->
            database.apply(language, content)
            folder.markApplied(path, content)
        }
        val target = folder.file(path)
        Files.createDirectories(target.parent)
        target.writeBytes(content)
    }

    /**
     * Deletes [path] from the folder. One MoneyLog brings is laid there again as MoneyLog has it,
     * and follows MoneyLog's from now on.
     */
    fun delete(path: String) {
        val checked = checked(path)
        require(databaseLanguage(checked) == null || TranslationFiles.inVolume(checked) != null) { "The database's names are no file to delete." }
        if (TranslationFiles.bundled.containsKey(checked)) folder.reset(checked)
        else {
            Files.deleteIfExists(folder.file(checked))
            folder.forget(checked)
        }
        folder.reload()
    }

    /** A new language, its texts English until translated; everyone may choose it once the folder is read anew. */
    fun create(code: String): TranslationLanguage {
        val language = code.trim().lowercase()
        require(TranslationFiles.LANGUAGE_CODE.matches(language)) { "A language code has two or three letters, e.g. fr." }
        require(language !in codes()) { "MoneyLog speaks this language already." }
        listOf("ui", "texts").forEach { kind ->
            val target = folder.file("i18n/$kind.$language.json")
            Files.createDirectories(target.parent)
            target.writeBytes("{}\n".toByteArray())
        }
        // A new language's pages are the English ones in use, to translate from there.
        (PAGES - SHARED_PAGES).forEach { page ->
            val target = folder.file("i18n/$page.$language.md")
            Files.createDirectories(target.parent)
            target.writeBytes((TranslationFiles.text("i18n/$page.$ENGLISH.md") ?: "").toByteArray())
        }
        preparing += language
        folder.reload()
        return spoken().single { it.code == language }
    }

    /** Takes out a language added in the folder: its files, its names in the database, and the accounts' choice of it. */
    fun deleteLanguage(code: String) {
        require(code in codes()) { "MoneyLog does not speak this language." }
        require(!TranslationFiles.isBundled(code)) { "A language MoneyLog brings cannot be deleted." }
        // Word lists MoneyLog brings of the language, e.g. for reading titles, stay.
        TranslationFiles.volumePaths().filter { TranslationFiles.languageOf(it) == code && it !in TranslationFiles.bundled }.forEach { path ->
            Files.deleteIfExists(folder.file(path))
            folder.forget(path)
        }
        database.remove(code)
        preparing -= code
        folder.reload()
    }

    /** The texts of [file] in [language], each with the English one beside it. */
    fun entries(language: String, file: String): TranslationEntries {
        requireEditable(language, file)
        val english = flat(file, ENGLISH)
        val own = flat(file, language, bundledOnly = true)
        val current = flat(file, language)
        val keys = if (file == "errors") (english.keys + current.keys + errorKeys()).distinct().sorted() else english.keys.toList()
        val entries = keys.map { key ->
            TranslationEntry(key, english[key] ?: key, own[key], current[key])
        }
        return TranslationEntries(language, file, entries)
    }

    /**
     * Saves [entries] of [file] in [language]: an empty one is none, so English shows. The file in the
     * folder keeps all texts, so it can be read and copied whole.
     */
    fun save(language: String, file: String, entries: Map<String, String?>): TranslationEntries {
        requireEditable(language, file)
        val path = "i18n/$file.$language.json"
        val texts = flat(file, language).toMutableMap()
        entries.forEach { (key, value) ->
            val text = value?.takeIf(String::isNotBlank)
            if (text == null) {
                // English is what every other language falls back on: it keeps MoneyLog's own.
                if (language == ENGLISH) flat(file, ENGLISH, bundledOnly = true)[key]?.let { texts[key] = it } else texts.remove(key)
            } else texts[key] = text
        }
        val written = if (file in PAGE_FILES) unflattened(texts) else JsonNodeFactory.instance.objectNode().also { node ->
            texts.toSortedMap().forEach { (key, value) ->
                if (file == "texts" && value.contains('\n')) node.putArray(key).also { lines -> value.split('\n').forEach(lines::add) }
                else node.put(key, value)
            }
        }
        val target = folder.file(path)
        Files.createDirectories(target.parent)
        target.writeBytes(json.writerWithDefaultPrettyPrinter().writeValueAsBytes(written))
        folder.reload()
        return entries(language, file)
    }

    /** All files of [language], or of every language without one, as a ZIP, the database's names among them. */
    fun export(language: String?): ByteArray {
        require(language == null || language in codes()) { "MoneyLog does not speak this language." }
        val chosen = if (language == null) codes() else listOf(language)
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            files().filter { it.language in chosen || (language == null && it.language == null) }.forEach { file ->
                zip.putNextEntry(ZipEntry(file.path))
                zip.write(read(file.path))
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    /** The texts of the language's own file of [kind], e.g. `ui`, flat by key, with what the folder has, or MoneyLog's own alone. */
    private fun flat(kind: String, language: String, bundledOnly: Boolean = false): Map<String, String> {
        val path = "i18n/$kind.$language.json"
        val node = if (bundledOnly) TranslationFiles.bundledBytes(path)?.let(json::readTree) else TranslationFiles.json(path)
        val texts = linkedMapOf<String, String>()
        fun walk(prefix: String, value: JsonNode) {
            when {
                value.isObject && kind in PAGE_FILES -> value.properties().forEach { (key, child) -> walk(if (prefix.isEmpty()) key else "$prefix.$key", child) }
                value.isArray -> texts[prefix] = value.items().joinToString("\n") { it.stringValue() }
                value.isValueNode -> texts[prefix] = value.stringValue()
            }
        }
        node?.properties()?.forEach { (key, value) -> walk(key, value) }
        return texts
    }

    /** The English messages every language's errors file translates. */
    private fun errorKeys(): Set<String> =
        TranslationFiles.paths("i18n", "errors.", ".json").flatMap { path -> TranslationFiles.json(path)?.properties()?.map { it.key }.orEmpty() }.toSet()

    private fun unflattened(texts: Map<String, String>): ObjectNode {
        val root = JsonNodeFactory.instance.objectNode()
        texts.forEach { (key, value) ->
            val parts = key.split('.')
            val parent = parts.dropLast(1).fold(root) { node, part -> (node.get(part) as? ObjectNode) ?: node.putObject(part) }
            parent.put(parts.last(), value)
        }
        return root
    }

    private fun requireEditable(language: String, file: String) {
        require(file in EDITABLE) { "Only the texts of ${EDITABLE.joinToString()} are edited here." }
        require(language in codes()) { "MoneyLog does not speak this language." }
        require(!(file == "errors" && language == ENGLISH)) { "English messages are the keys of the others." }
    }

    /** [path] as a file of the translations folder may be named, e.g. `i18n/texts.de.json`. */
    private fun checked(path: String): String {
        val trimmed = path.trim().removePrefix("/")
        require(FILE.matches(trimmed)) { "A translation file is named like i18n/texts.de.json." }
        return trimmed
    }

    private fun databaseLanguage(path: String): String? =
        path.takeIf { it.substringAfterLast('/').startsWith(TranslationFolder.DATABASE_PREFIX) }?.let(TranslationFiles::languageOf)

    private fun JsonNode.items(): List<JsonNode> = (0 until size()).map(::get)

    companion object {
        /** The files whose texts are changed one by one; the others, pages and flags, are replaced as files. */
        val EDITABLE = listOf("ui", "translationAdmin", "termsAcceptance", "money", "texts", "errors")

        /** The files of the pages' texts, keyed in levels: those of every page, and parts only some pages need. */
        val PAGE_FILES = listOf("ui", "translationAdmin", "termsAcceptance", "money")

        /** The pages whose text is a Markdown file of its own in each language, `i18n/<page>.<language>.md`. */
        val PAGES = listOf("help", "legal", "terms")

        /** The pages LogLib brings, the same in every Log app: never taken from the folder, nor written there. */
        val SHARED_PAGES = listOf("legal")
        private const val MAX_FILE_BYTES = 2 * 1024 * 1024
        private const val MAX_IMPORT_BYTES = 20 * 1024 * 1024
        private const val MAX_IMPORT_FILES = 500

        /** Where the path of an archive's entry begins, after any folders the archive puts it in. */
        private val FOLDER_START = Regex("""(?:^|(?<=/))i18n/""")
        private val FILE = Regex("""^i18n/[a-z][a-zA-Z0-9_-]*\.[a-z]{2,3}\.(?:json|svg|md)$""")

        fun flagPath(language: String) = "i18n/flag.$language.svg"
        fun databasePath(language: String) = "i18n/${TranslationFolder.DATABASE_PREFIX}$language.json"
    }
}
