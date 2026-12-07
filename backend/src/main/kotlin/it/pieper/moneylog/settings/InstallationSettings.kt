package it.pieper.moneylog.settings

import it.pieper.moneylog.jooq.tables.references.INSTALLATION_SETTINGS
import jakarta.mail.internet.InternetAddress
import org.jooq.DSLContext
import org.jooq.JSONB
import org.springframework.core.env.Environment
import org.springframework.http.HttpStatus
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.JavaMailSenderImpl
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.ObjectMapper
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Sending emails as the administrator sets it up. While [enabled] is off, nobody can register or
 * reset a password; only in development are the codes shown on screen instead.
 *
 * The [password] is written, never read: what the settings answer leaves it empty and says in
 * [passwordSet] whether there is one, and one sent empty keeps the one there is. Without a
 * [username] there is none.
 */
data class MailSettings(
    val enabled: Boolean = false,
    val host: String = "",
    val port: Int = 587,
    val username: String = "",
    val password: String = "",
    val passwordSet: Boolean = false,
    val startTls: Boolean = true,
    /** Sender address of MoneyLog's emails. */
    val from: String = "",
    /** The name mail programs show for the sender; without one, they show the address alone. */
    val fromName: String = DEFAULT_SENDER_NAME,
    /** Address of the MoneyLog frontend, for the links in emails. */
    val linkBaseUrl: String = "http://localhost:5175",
) {
    /** As the settings answer it: without the password, and whether there is one. */
    fun withoutSecrets() = copy(password = "", passwordSet = password.isNotEmpty())

    /** As sent by the settings, with the password of [stored] where none was typed. */
    fun keepingSecrets(stored: MailSettings) = copy(
        password = if (username.isBlank()) "" else password.ifEmpty { stored.password },
        passwordSet = false,
    )

    /** The sender as mail programs show it: the [from] address under [fromName], if there is one. */
    fun sender(): String =
        if (fromName.isBlank()) from else InternetAddress(from, fromName, Charsets.UTF_8.name()).toString()

    companion object {
        const val DEFAULT_SENDER_NAME = "MoneyLog noreply"
    }
}

/**
 * The installation's settings that the administrator keeps in the settings rather than in
 * config/moneylog.yml: sending emails. Until they are saved, what config/moneylog.yml says counts
 * for them.
 */
@Service
class InstallationSettings(
    private val dsl: DSLContext,
    private val json: ObjectMapper,
    private val environment: Environment,
    private val secrets: SecretCipher,
) {
    @Volatile private var mailCache: MailSettings? = null

    /** Reads the settings anew next time, e.g. after the database changed underneath. */
    fun forget() {
        mailCache = null
    }

    /** The email settings in effect. */
    @Transactional(readOnly = true)
    fun mail(): MailSettings = mailCache ?: (stored(MAIL, MailSettings::class.java)?.opened() ?: configuredMail()).also { mailCache = it }

    @Transactional
    fun updateMail(settings: MailSettings): MailSettings {
        val checked = checkedMail(settings.keepingSecrets(mail()))
        store(MAIL, checked.sealed())
        mailCache = null
        return checked
    }

    /** The email settings without stray spaces; fails for what cannot work. */
    fun checkedMail(settings: MailSettings): MailSettings {
        val trimmed = settings.copy(
            host = settings.host.trim(),
            username = settings.username.trim(),
            from = settings.from.trim(),
            fromName = settings.fromName.trim(),
            linkBaseUrl = settings.linkBaseUrl.trim().trimEnd('/'),
        )
        check(trimmed.port in 1..65535, "The port is a number from 1 to 65535.")
        check(trimmed.from.isEmpty() || EMAIL.matches(trimmed.from), "Email must be valid.")
        check(trimmed.fromName.length <= 100 && trimmed.fromName.none { it.isISOControl() }, "The sender name has at most 100 characters on one line.")
        check(URL.matches(trimmed.linkBaseUrl), "The address of MoneyLog starts with http:// or https://.")
        check(!trimmed.enabled || (trimmed.host.isNotEmpty() && trimmed.from.isNotEmpty()), "Sending emails needs a mail server and a sender address.")
        return trimmed
    }

    /** Sends with the email settings in effect. */
    fun mailSender(settings: MailSettings = mail()): JavaMailSender = JavaMailSenderImpl().apply {
        host = settings.host
        port = settings.port
        if (settings.username.isNotEmpty()) {
            username = settings.username
            password = settings.password
        }
        javaMailProperties["mail.smtp.auth"] = settings.username.isNotEmpty().toString()
        javaMailProperties["mail.smtp.starttls.enable"] = settings.startTls.toString()
        // Without this a server that offers no encryption, or an attacker who hides the offer, gets the mail and the password in the clear.
        javaMailProperties["mail.smtp.starttls.required"] = settings.startTls.toString()
        javaMailProperties["mail.smtp.connectiontimeout"] = "10000"
        javaMailProperties["mail.smtp.timeout"] = "10000"
    }

    private fun <T : Any> stored(name: String, type: Class<T>): T? =
        dsl.select(INSTALLATION_SETTINGS.VALUE).from(INSTALLATION_SETTINGS).where(INSTALLATION_SETTINGS.NAME.eq(name))
            .fetchOne(INSTALLATION_SETTINGS.VALUE)
            ?.let { json.readValue(it.data(), type) }

    private fun store(name: String, value: Any) {
        val document = JSONB.valueOf(json.writeValueAsString(value))
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        dsl.insertInto(INSTALLATION_SETTINGS)
            .set(INSTALLATION_SETTINGS.NAME, name)
            .set(INSTALLATION_SETTINGS.VALUE, document)
            .set(INSTALLATION_SETTINGS.UPDATED_AT, now)
            .onConflict(INSTALLATION_SETTINGS.NAME).doUpdate()
            .set(INSTALLATION_SETTINGS.VALUE, document)
            .set(INSTALLATION_SETTINGS.UPDATED_AT, now)
            .execute()
    }

    // The database keeps the password encrypted; see SecretCipher.
    private fun MailSettings.sealed() = copy(password = secrets.seal(MAIL_PASSWORD, password))

    private fun MailSettings.opened() = copy(password = secrets.open(MAIL_PASSWORD, password))

    /** What config/moneylog.yml says about sending emails, for an installation that never saved them. */
    private fun configuredMail() = MailSettings(
        enabled = environment.getProperty("moneylog.mail.enabled", Boolean::class.java, false),
        host = environment.getProperty("spring.mail.host", ""),
        port = environment.getProperty("spring.mail.port", Int::class.java, 587),
        username = environment.getProperty("spring.mail.username", ""),
        password = environment.getProperty("spring.mail.password", ""),
        startTls = environment.getProperty("spring.mail.properties.mail.smtp.starttls.enable", Boolean::class.java, true),
        from = environment.getProperty("moneylog.mail.from", ""),
        fromName = environment.getProperty("moneylog.mail.from-name", MailSettings.DEFAULT_SENDER_NAME),
        linkBaseUrl = environment.getProperty("moneylog.mail.link-base-url", "http://localhost:5175"),
    )

    private fun check(valid: Boolean, message: String) {
        if (!valid) throw ResponseStatusException(HttpStatus.BAD_REQUEST, message)
    }

    private companion object {
        const val MAIL = "MAIL"
        const val MAIL_PASSWORD = "mail password"
        val EMAIL = Regex("\\A[^\\s@]{1,64}@[^\\s@.]+(?:\\.[^\\s@.]+)+\\z")
        val URL = Regex("https?://\\S+")
    }
}
