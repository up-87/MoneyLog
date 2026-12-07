package it.pieper.moneylog.translations

import it.pieper.moneylog.ENGLISH
import org.slf4j.LoggerFactory
import org.springframework.core.io.Resource
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readBytes

/**
 * The files MoneyLog's languages are made of, by their path, e.g. `i18n/texts.de.json`: those
 * MoneyLog brings, and those of the same path in [directory], the translations folder of the data
 * volume. A JSON file there counts key by key over MoneyLog's own, so a key MoneyLog adds later
 * is there too; any other file there takes the place of its own.
 * A file there of a language MoneyLog lacks is a language of its own, see [languages].
 *
 * What is read from the files is kept in memory, see [reloaded]: they are read anew when MoneyLog
 * starts and when the administrator has them reloaded, see [reload].
 */
object TranslationFiles {
    private val log = LoggerFactory.getLogger(javaClass)
    private val json = JsonMapper.builder().build()

    /** The folders of the files, as in MoneyLog's own resources. */
    val FOLDERS = listOf("i18n")

    /** A language's code, e.g. "de", as the files and the accounts name it. */
    val LANGUAGE_CODE = Regex("[a-z]{2,3}")

    /** The language a file is in: the last but one part of its name, e.g. "de" of `texts.de.json`. */
    private val LANGUAGE_OF = Regex("""^.+\.([a-z]{2,3})\.[a-z]+$""")

    /** The files a language is made of, any of which makes it one MoneyLog speaks. */
    private val MARKS = Regex("""^i18n/(?:ui|texts)\.([a-z]{2,3})\.json$""")

    /** The translations folder of the data volume; null keeps to MoneyLog's own files, e.g. in unit tests. */
    @Volatile var directory: Path? = null
        set(value) {
            field = value
            reload()
        }

    private val kept = CopyOnWriteArrayList<Reloaded<*>>()

    /** MoneyLog's own files, by their path. */
    val bundled: Map<String, Resource> by lazy {
        val resolver = PathMatchingResourcePatternResolver()
        FOLDERS.flatMap { folder ->
            resolver.getResources("classpath*:$folder/*").filter { it.isReadable && it.filename != null }.map { "$folder/${it.filename}" to it }
        }.toMap().toSortedMap()
    }

    /** Has everything read from the files read anew, each the next time it is asked for. */
    fun reload() = kept.forEach(Reloaded<*>::forget)

    /** What [load] reads from the files, kept in memory until [reload]: asking for it costs no more than a field. */
    fun <T> reloaded(load: () -> T): Reloaded<T> = Reloaded(load).also(kept::add)

    /** A value read from the files; ask for it by calling it. */
    class Reloaded<T> internal constructor(private val load: () -> T) {
        @Volatile private var value: Any? = UNREAD

        @Suppress("UNCHECKED_CAST")
        operator fun invoke(): T {
            val known = value
            if (known !== UNREAD) return known as T
            return load().also { value = it }
        }

        internal fun forget() {
            value = UNREAD
        }
    }

    private val UNREAD = Any()

    /** The file of [path] in the volume, where it is there. */
    fun inVolume(path: String): Path? = directory?.resolve(path)?.takeIf { it.isRegularFile() }

    /** The paths of the files in the volume. */
    fun volumePaths(): List<String> {
        val root = directory ?: return emptyList()
        return FOLDERS.flatMap { folder ->
            val dir = root.resolve(folder)
            if (!Files.isDirectory(dir)) emptyList()
            else Files.list(dir).use { files -> files.filter { it.isRegularFile() && !it.name.startsWith(".") }.map { "$folder/${it.name}" }.toList() }
        }.sorted()
    }

    /** All paths, MoneyLog's own and those in the volume. */
    fun paths(): List<String> = (bundled.keys + volumePaths()).distinct().sorted()

    /** The paths in [folder] whose names are [prefix], a language and [suffix], e.g. `texts.` and `.json`. */
    fun paths(folder: String, prefix: String, suffix: String): List<String> =
        paths().filter { it.startsWith("$folder/$prefix") && it.endsWith(suffix) && languageOf(it) != null }

    /** The language of the file at [path], or null where its name names none. */
    fun languageOf(path: String): String? = LANGUAGE_OF.find(path.substringAfterLast('/'))?.groupValues?.get(1)

    /** MoneyLog's own content of [path], or null where it brings none. */
    fun bundledBytes(path: String): ByteArray? = bundled[path]?.inputStream?.use { it.readBytes() }

    /** The content of [path]: the volume's where it has the file, otherwise MoneyLog's own. */
    fun bytes(path: String): ByteArray? = inVolume(path)?.readBytes() ?: bundledBytes(path)

    /** The text of [path], as [bytes]. */
    fun text(path: String): String? = bytes(path)?.toString(Charsets.UTF_8)

    /**
     * The JSON of [path]: MoneyLog's own, and over it key by key the volume's. A file in the volume
     * that is no JSON is passed over, so a slip there never takes the texts down.
     */
    fun json(path: String): JsonNode? {
        val own = bundledBytes(path)?.let(json::readTree)
        val theirs = inVolume(path)?.let { file ->
            try {
                json.readTree(file.readBytes())
            } catch (exception: Exception) {
                log.warn("Translation file {} is no valid JSON and is passed over: {}", path, exception.message)
                null
            }
        }
        return when {
            own == null -> theirs
            theirs == null -> own
            else -> merged(own.deepCopy(), theirs)
        }
    }

    /** [base] with [over] written over it, objects key by key. */
    fun merged(base: JsonNode, over: JsonNode): JsonNode {
        if (base !is ObjectNode || !over.isObject) return over
        over.properties().forEach { (key, value) ->
            val current = base.get(key)
            base.set(key, if (current != null && current.isObject && value.isObject) merged(current, value) else value)
        }
        return base
    }

    /** MoneyLog's languages, English first: one for each `i18n/ui.<language>.json` or `i18n/texts.<language>.json`. */
    val languages = reloaded {
        listOf(ENGLISH) + paths().mapNotNull { MARKS.find(it)?.groupValues?.get(1) }.filter { it != ENGLISH }.distinct().sorted()
    }

    /** Whether MoneyLog brings [language] itself, so it cannot be deleted. */
    fun isBundled(language: String): Boolean =
        bundled.keys.any { MARKS.find(it)?.groupValues?.get(1) == language }
}
