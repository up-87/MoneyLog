package it.pieper.moneylog.moderation

import it.pieper.moneylog.Texts

/** The team's emails, in the language of whoever receives them; the texts are in `i18n/texts.<language>.json`. */
internal object ModerationMails {
    fun accountDeleted(to: String, language: String, username: String, reason: String?) =
        mail(to, language, "accountDeleted", reason, "username" to username)

    private fun mail(to: String, language: String, name: String, reason: String?, vararg values: Pair<String, String>) = OutgoingMail(
        to,
        Texts.get("mail.$name.subject", language),
        Texts.get("mail.$name.text", language, *values) + reason?.let { "\n\n" + Texts.get("mail.reason", language, "reason" to it) }.orEmpty(),
    )
}
