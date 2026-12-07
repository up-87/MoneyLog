package it.pieper.moneylog.auth.application

import it.pieper.moneylog.Texts
import it.pieper.moneylog.auth.persistence.EmailVerification
import it.pieper.moneylog.auth.persistence.EmailVerificationRepository
import it.pieper.moneylog.auth.persistence.User
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.auth.persistence.VerificationPurpose
import it.pieper.moneylog.settings.InstallationSettings
import it.pieper.moneylog.spokenLanguage
import org.slf4j.LoggerFactory
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.mail.MailException
import org.springframework.mail.SimpleMailMessage
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.util.UriComponentsBuilder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneOffset
import it.pieper.loglib.federation.AccountSync
import java.util.Base64
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Confirms that an account's owner can read its email address: a new account's first one, the new
 * address of a confirmed one, or the address of an account whose password was forgotten. A short
 * code goes out by email, both as a link and to type in; it expires after a day (an hour for a new
 * password) and allows a few mistyped attempts. While a code that went out stays good for more than
 * ten minutes, asking again sends no second one: its email is probably on its way or among the
 * spam, and a new code would make the one in it worthless. While sending emails is switched off in the
 * settings, nothing is sent and nothing can be confirmed; only under the `dev` profile the code is
 * shown on screen instead, where anyone can confirm any address.
 */
@Service
class EmailVerificationService(
    private val settings: InstallationSettings,
    private val verifications: EmailVerificationRepository,
    private val users: UserRepository,
    private val accountSync: AccountSync,
    environment: Environment,
) {
    private val random = SecureRandom()

    /** Whether codes are shown on screen while mail is off: in development and in tests, never in an installation. */
    @Volatile
    internal var codesOnScreen = environment.acceptsProfiles(Profiles.of("dev", "test"))

    // Emails whose sending must not be told from the time the answer takes, nor hold it up.
    private val background = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue(BACKGROUND_QUEUE),
        { task -> Thread(task, "moneylog-mail").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy(),
    )

    /** Whether a code can reach its owner at all: by email, or on screen in development. */
    fun available(): Boolean = settings.mail().enabled || codesOnScreen

    /**
     * Starts a confirmation with a new code, unless it could reach nobody. Returns the code only in
     * development while mail is off, for the page to show.
     */
    @Transactional
    fun start(user: User): String? {
        if (!available() || underway(user.id)) return null
        val code = newCode()
        verifications.replace(user.id, hash(user.id, code), OffsetDateTime.now(ZoneOffset.UTC).plus(VALIDITY))
        if (!settings.mail().enabled) return code
        send(user, code)
        return null
    }

    /**
     * Starts confirming [newEmail] as a confirmed account's new address; the old one stays until
     * then. The code goes to the new address, unless an account has it already ([taken]): then
     * no email goes anywhere, and the change waits for a code nobody has. Returns the code only in
     * development while mail is off, for the page to show.
     */
    @Transactional
    fun startChange(user: User, newEmail: String, taken: Boolean = false): String? {
        if (underway(user.id, newEmail = newEmail)) return null
        val code = newCode()
        verifications.replace(user.id, hash(user.id, code), OffsetDateTime.now(ZoneOffset.UTC).plus(VALIDITY), newEmail)
        if (!settings.mail().enabled) return code
        if (!taken) sendChange(user, newEmail, code)
        return null
    }

    /**
     * Sends an unconfirmed account another code because its owner asked for one, which makes the
     * earlier one worthless; nothing happens within a minute of the last, as that email is hardly
     * there yet. It is sent in the background, so that the answer takes as long as for an account
     * that does not exist. Returns the code only in development while mail is off, for the page to
     * show.
     */
    @Transactional
    fun resend(user: User): String? {
        if (!available()) return null
        val last = verifications.find(user.id)
        // A change of address is confirmed from the account's settings, not from here.
        if (last?.newEmail != null) return null
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        if (last != null && last.createdAt.isAfter(now.minus(RESEND_AFTER))) return null
        val code = newCode()
        verifications.replace(user.id, hash(user.id, code), now.plus(VALIDITY))
        if (!settings.mail().enabled) return code
        val message = confirmation(user, code)
        val sender = settings.mailSender()
        background.execute {
            runCatching { sender.send(message) }.onFailure { log.warn("The email with a new confirmation code could not be sent.", it) }
        }
        return null
    }

    /** The address a confirmed account is changing to, while its code is still good. */
    @Transactional(readOnly = true)
    fun pendingChange(userId: UUID): String? =
        verifications.find(userId)?.takeIf { usable(it) }?.newEmail

    /** Gives up a change of address that was not confirmed. */
    @Transactional
    fun cancelChange(userId: UUID) {
        if (verifications.find(userId)?.newEmail != null) verifications.delete(userId)
    }

    /** Confirms the account named by username or email address; null when the code does not fit. */
    @Transactional
    fun confirm(login: String, code: String): User? {
        val user = (if ('@' in login) users.findByEmailIgnoreCase(login.trim()) else users.findByUsernameIgnoreCase(login.trim()))
            ?: return null
        if (user.emailVerified) return null
        val pending = matching(user, code) ?: return null
        if (pending.newEmail != null) return null
        users.markEmailVerified(user.id)
        verifications.delete(user.id)
        return user.copy(emailVerified = true).also { accountSync.emailConfirmed(it.id) }
    }

    /**
     * The new address the code confirms for this account, which the caller then stores; null when
     * the code does not fit or no change waits.
     */
    @Transactional
    fun confirmChange(user: User, code: String): String? {
        if (verifications.find(user.id)?.newEmail == null) return null
        val pending = matching(user, code) ?: return null
        verifications.delete(user.id)
        return pending.newEmail
    }

    /**
     * Starts resetting the forgotten password of an account with an address; the code goes to that
     * address and replaces an earlier reset's; it is sent in the background, so that the answer takes
     * as long as for an account that does not exist. Returns the code only in development while
     * mail is off, for the page to show.
     */
    @Transactional
    fun startPasswordReset(user: User): String? {
        val email = requireNotNull(user.email)
        if (!available() || underway(user.id, VerificationPurpose.PASSWORD_RESET)) return null
        val code = newCode()
        verifications.replace(
            user.id, hash(user.id, code), OffsetDateTime.now(ZoneOffset.UTC).plus(RESET_VALIDITY), purpose = VerificationPurpose.PASSWORD_RESET,
        )
        if (!settings.mail().enabled) return code
        sendPasswordReset(user, email, code)
        return null
    }

    /**
     * Whether the code allows this account a new password; it works once. Reading it also proves the
     * address, so an account that had not confirmed its address yet counts as confirmed.
     */
    @Transactional
    fun confirmPasswordReset(user: User, code: String): Boolean {
        matching(user, code, VerificationPurpose.PASSWORD_RESET) ?: return false
        verifications.delete(user.id, VerificationPurpose.PASSWORD_RESET)
        if (!user.emailVerified) {
            users.markEmailVerified(user.id)
            verifications.delete(user.id)
        }
        return true
    }

    /** The pending confirmation when the code fits it; a code that does not fit counts as an attempt. */
    private fun matching(user: User, code: String, purpose: VerificationPurpose = VerificationPurpose.EMAIL): EmailVerification? {
        val pending = verifications.find(user.id, purpose)?.takeIf { usable(it) } ?: return null
        val matches = MessageDigest.isEqual(
            hash(user.id, normalize(code)).toByteArray(Charsets.UTF_8),
            pending.codeHash.toByteArray(Charsets.UTF_8),
        )
        if (!matches) {
            verifications.recordFailedAttempt(user.id, purpose)
            return null
        }
        return pending
    }

    /** Whether an email with a code for just this went out and the code stays good for a while, so no other is sent. */
    private fun underway(userId: UUID, purpose: VerificationPurpose = VerificationPurpose.EMAIL, newEmail: String? = null): Boolean {
        // On screen there is no email to wait for, and the page has only the code it is given.
        if (!settings.mail().enabled) return false
        val pending = verifications.find(userId, purpose)?.takeIf { usable(it) } ?: return false
        return pending.newEmail == newEmail && pending.expiresAt.isAfter(OffsetDateTime.now(ZoneOffset.UTC).plus(RESEND_BEFORE_EXPIRY))
    }

    private fun usable(pending: EmailVerification) =
        pending.failedAttempts < MAX_ATTEMPTS && !pending.expiresAt.isBefore(OffsetDateTime.now(ZoneOffset.UTC))

    private fun link(path: String, user: User, code: String) =
        UriComponentsBuilder.fromUriString(settings.mail().linkBaseUrl)
            .path(path)
            .queryParam("account", user.username)
            .queryParam("code", code)
            .encode()
            .build()
            .toUriString()

    private fun sendChange(user: User, newEmail: String, code: String) {
        val link = link("/confirm-email", user, code)
        val language = spokenLanguage(LocaleContextHolder.getLocale().language)
        val message = SimpleMailMessage().apply {
            from = settings.mail().sender()
            setTo(newEmail)
            subject = Texts.get("mail.emailChange.subject", language)
            text = Texts.get("mail.emailChange.text", language, "username" to user.username, "link" to link, "code" to code)
        }
        delivering { settings.mailSender().send(message) }
    }

    private fun sendPasswordReset(user: User, email: String, code: String) {
        val link = link("/reset-password", user, code)
        val language = spokenLanguage(LocaleContextHolder.getLocale().language)
        val message = SimpleMailMessage().apply {
            from = settings.mail().sender()
            setTo(email)
            subject = Texts.get("mail.passwordReset.subject", language)
            text = Texts.get("mail.passwordReset.text", language, "username" to user.username, "link" to link, "code" to code)
        }
        // The sender is made here: the settings are read within the request.
        val sender = settings.mailSender()
        background.execute {
            runCatching { sender.send(message) }.onFailure { log.warn("The email for a new password could not be sent.", it) }
        }
    }

    private fun send(user: User, code: String) = delivering { settings.mailSender().send(confirmation(user, code)) }

    /**
     * Sends while the person who typed the address waits for the answer: only so can they be told
     * that the mail server took nothing for it, and correct it. Nothing started stays behind.
     */
    private fun delivering(send: () -> Unit) = try {
        send()
    } catch (failed: MailException) {
        log.warn("A confirmation email could not be sent.", failed)
        throw IllegalArgumentException("The confirmation email could not be sent. Check the address.")
    }

    /** In the language of the request, so made within it. */
    private fun confirmation(user: User, code: String): SimpleMailMessage {
        val link = link("/verify-email", user, code)
        val language = spokenLanguage(LocaleContextHolder.getLocale().language)
        return SimpleMailMessage().apply {
            from = settings.mail().sender()
            setTo(requireNotNull(user.email))
            subject = Texts.get("mail.emailConfirmation.subject", language)
            text = Texts.get("mail.emailConfirmation.text", language, "username" to user.username, "link" to link, "code" to code)
        }
    }

    /** Eight characters without look-alikes such as 0 and O, shown as `ABCD-EFGH`. */
    private fun newCode(): String {
        val characters = (1..CODE_LENGTH).map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }.joinToString("")
        return "${characters.take(4)}-${characters.drop(4)}"
    }

    /** Typed codes may differ in case, spaces and the dash. */
    private fun normalize(code: String): String {
        val characters = code.uppercase().filter { it in CODE_ALPHABET }
        return if (characters.length == CODE_LENGTH) "${characters.take(4)}-${characters.drop(4)}" else characters
    }

    private fun hash(userId: UUID, code: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$userId:$code".toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private companion object {
        val log = LoggerFactory.getLogger(EmailVerificationService::class.java)
        const val BACKGROUND_QUEUE = 100
        val VALIDITY: Duration = Duration.ofHours(24)
        val RESET_VALIDITY: Duration = Duration.ofHours(1)
        val RESEND_BEFORE_EXPIRY: Duration = Duration.ofMinutes(10)
        val RESEND_AFTER: Duration = Duration.ofMinutes(1)
        const val MAX_ATTEMPTS = 5
        const val CODE_LENGTH = 8
        const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
