package it.pieper.moneylog.legal

import it.pieper.moneylog.Texts
import it.pieper.moneylog.jooq.tables.references.USERS
import it.pieper.moneylog.moderation.Mailer
import it.pieper.moneylog.moderation.OutgoingMail
import it.pieper.moneylog.settings.InstallationSettings
import jakarta.annotation.PreDestroy
import org.jooq.DSLContext
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Emails every account with a confirmed address about a version of the terms, in its language:
 * that it must accept the version or that the version applies from its date, with a link to the
 * terms. The emails go out one after another in the background, so the administrator need not wait.
 */
@Service
class TermsMail(
    private val terms: TermsService,
    private val mailer: Mailer,
    private val settings: InstallationSettings,
    private val dsl: DSLContext,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val sender = Executors.newSingleThreadExecutor { Thread(it, "terms-mail").apply { isDaemon = true } }

    /**
     * Notes [version] as announced, then emails the accounts about it; returns how many are emailed.
     * Refused while sending emails is off, so no version counts as announced that went to nobody.
     */
    fun announce(version: LocalDate): Int {
        require(settings.mail().enabled) { "Sending emails is off; switch it on in the settings first." }
        val mails = mails(terms.markAnnounced(version))
        sender.execute {
            val failed = mailer.send(mails)
            if (failed > 0) log.warn("{} of {} emails about the terms of {} could not be sent", failed, mails.size, version)
        }
        return mails.size
    }

    /** The email about [version] to every account with a confirmed address, linking to that very version of the terms. */
    internal fun mails(version: TermsVersion): List<OutgoingMail> {
        val body = if (version.mustAccept) "mail.termsChanged.mustAccept" else "mail.termsChanged.applies"
        val link = mailer.link("$TERMS_PAGE?version=${version.version}")
        return dsl.select(USERS.USERNAME, USERS.EMAIL, USERS.LANGUAGE).from(USERS)
            .where(USERS.EMAIL.isNotNull, USERS.EMAIL_VERIFIED_AT.isNotNull)
            .fetch { (username, email, language) ->
                OutgoingMail(
                    email!!,
                    Texts.get("mail.termsChanged.subject", language!!),
                    Texts.get(body, language, "username" to username, "date" to date(version.version, language), "link" to link),
                )
            }
    }

    @PreDestroy
    fun stop() {
        sender.shutdown()
    }

    private fun date(version: LocalDate, language: String) =
        version.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.forLanguageTag(language)))

    private companion object {
        const val TERMS_PAGE = "/nutzungsbedingungen"
    }
}
