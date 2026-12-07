package it.pieper.moneylog.moderation

import it.pieper.moneylog.settings.InstallationSettings
import org.slf4j.LoggerFactory
import org.springframework.mail.SimpleMailMessage
import org.springframework.stereotype.Service

/** An email to send once what it tells of is committed. */
data class OutgoingMail(val to: String, val subject: String, val text: String)

/** What came of a moderation's emails, for whoever moderated: how many did not go out. */
data class ModerationOutcome(val mailsFailed: Int = 0)

/**
 * Sends the team's emails. They go out after the transaction, so a mail server that is down never
 * undoes a moderation, and what could not be sent is counted rather than thrown.
 */
@Service
class Mailer(private val settings: InstallationSettings) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Sends the emails and returns how many could not be sent; while mail is off, that is all. */
    fun send(mails: List<OutgoingMail>): Int = mails.count { !send(it) }

    private fun send(mail: OutgoingMail): Boolean {
        val current = settings.mail()
        if (!current.enabled) return false
        return runCatching {
            settings.mailSender().send(
                SimpleMailMessage().apply {
                    from = current.sender()
                    setTo(mail.to)
                    subject = mail.subject
                    text = mail.text
                },
            )
        }.onFailure { log.warn("An email from the team could not be sent", it) }.isSuccess
    }

    /** An address in MoneyLog, for links in emails. */
    fun link(path: String): String = settings.mail().linkBaseUrl.trimEnd('/') + path
}
