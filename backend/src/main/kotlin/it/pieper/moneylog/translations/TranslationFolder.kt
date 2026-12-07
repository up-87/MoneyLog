package it.pieper.moneylog.translations

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText

/**
 * The translations folder in the data volume, `moneylog.translations.path`: MoneyLog lays its own
 * files there, so they can be read and replaced by real files, see [TranslationFiles]. A file laid
 * there that nobody changed follows MoneyLog's own when that changes with a new version; one that was
 * changed stays as it is, and only keys MoneyLog adds come in beside it. Files put there by hand count
 * once MoneyLog starts or the translations are reloaded, a `database.<language>.json` as well, see
 * [TranslationDatabase].
 */
@Component
class TranslationFolder(
    @Value("\${moneylog.translations.path:./data/translations}") private val root: Path,
    private val database: TranslationDatabase,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    init {
        try {
            root.createDirectories()
            lay()
            TranslationFiles.directory = root
        } catch (exception: Exception) {
            // Without the folder MoneyLog keeps to its own files.
            log.warn("The translations folder {} cannot be used: {}", root.toAbsolutePath(), exception.message)
        }
    }

    /** Where the folder is, as the page on the translations names it. */
    val path: String get() = root.toAbsolutePath().normalize().toString()

    /** Lays MoneyLog's own files into the folder, where they are missing or nobody changed them. */
    private fun lay() {
        TranslationFiles.bundled.keys.forEach { path ->
            if (path.substringAfterLast('/').startsWith(DATABASE_PREFIX)) return@forEach
            val own = TranslationFiles.bundledBytes(path) ?: return@forEach
            val target = root.resolve(path)
            val marker = root.resolve(LAID).resolve("$path.sha256")
            val untouched = !target.exists() || (marker.exists() && marker.readText() == sha256(target.readBytes()))
            if (!untouched) return@forEach
            target.parent.createDirectories()
            if (!target.exists() || !target.readBytes().contentEquals(own)) target.writeBytes(own)
            marker.parent.createDirectories()
            marker.writeText(sha256(own))
        }
    }

    /** Takes in the database's names laid in the folder, once the database is ready. */
    @EventListener(ApplicationReadyEvent::class)
    fun started() {
        if (TranslationFiles.directory != null) applyDatabaseFiles()
    }

    /** Reads the folder anew, e.g. after files were put there by hand, and takes in the database's names laid there. */
    fun reload() {
        TranslationFiles.reload()
        if (TranslationFiles.directory != null) applyDatabaseFiles()
    }

    /** Takes in each `database.<language>.json` changed since it was taken in last. */
    private fun applyDatabaseFiles() {
        TranslationFiles.volumePaths().filter { it.substringAfterLast('/').startsWith(DATABASE_PREFIX) }.forEach { path ->
            val language = TranslationFiles.languageOf(path) ?: return@forEach
            val content = root.resolve(path).readBytes()
            val marker = root.resolve(APPLIED).resolve("$path.sha256")
            val sum = sha256(content)
            if (marker.exists() && marker.readText() == sum) return@forEach
            try {
                val changed = database.apply(language, content)
                log.info("Took in {} names of {} from {}", changed, language, path)
            } catch (exception: Exception) {
                log.warn("The database's names in {} cannot be taken in: {}", path, exception.message)
            }
            marker.parent.createDirectories()
            marker.writeText(sum)
        }
    }

    /** Marks [path], a `database.<language>.json` written by MoneyLog, as taken in already. */
    fun markApplied(path: String, content: ByteArray) {
        val marker = root.resolve(APPLIED).resolve("$path.sha256")
        marker.parent.createDirectories()
        marker.writeText(sha256(content))
    }

    /** Forgets that [path] was laid by MoneyLog, e.g. as it is deleted. */
    fun forget(path: String) {
        Files.deleteIfExists(root.resolve(LAID).resolve("$path.sha256"))
        Files.deleteIfExists(root.resolve(APPLIED).resolve("$path.sha256"))
    }

    /** Marks [path] as laid by MoneyLog with its own content again, so it follows MoneyLog's from now on. */
    fun reset(path: String) {
        val own = TranslationFiles.bundledBytes(path) ?: return
        val target = root.resolve(path)
        target.parent.createDirectories()
        target.writeBytes(own)
        val marker = root.resolve(LAID).resolve("$path.sha256")
        marker.parent.createDirectories()
        marker.writeText(sha256(own))
    }

    /** The file of [path] in the folder, to write it. */
    fun file(path: String): Path = root.resolve(path)

    private fun sha256(content: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }

    companion object {
        const val DATABASE_PREFIX = "database."
        /** Where the folder notes what MoneyLog laid there, and which database files it took in. */
        private const val LAID = ".laid"
        private const val APPLIED = ".applied"
    }
}
