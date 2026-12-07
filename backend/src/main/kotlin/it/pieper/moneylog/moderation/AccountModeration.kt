package it.pieper.moneylog.moderation

import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.User
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

/** Deleting an account: optionally an email saying so, and a pattern to block the address by. */
data class DeleteAccountAsStaffRequest(val sendEmail: Boolean = false, val reason: String? = null, val blockPattern: String? = null)

/**
 * The team deleting an account: the deletion and the blocked address happen together; the email
 * goes out afterwards, so a mail server that is down undoes nothing. It only goes to a confirmed
 * address, in the language of its owner.
 */
@Service
class AccountModeration(
    private val userStore: UserStore,
    private val blocks: EmailBlocks,
    private val mailer: Mailer,
    private val transaction: TransactionTemplate,
) {
    fun deleteAccount(actorId: UUID, targetId: UUID, request: DeleteAccountAsStaffRequest): ModerationOutcome {
        val reason = reason(request.reason)
        val mails = transaction.execute {
            val target = userStore.findById(targetId)
            userStore.deleteAccountAsStaff(actorId, targetId)
            request.blockPattern?.takeIf(String::isNotBlank)?.let { blocks.add(actorId, EmailBlockRequest(it, "@${target?.username}")) }
            listOfNotNull(
                target?.takeIf { request.sendEmail && mailable(it) }
                    ?.let { ModerationMails.accountDeleted(it.email!!, it.language, it.username, reason) },
            )
        }!!
        return ModerationOutcome(mailer.send(mails))
    }

    private fun mailable(user: User) = user.emailVerified && user.email != null

    private fun reason(reason: String?): String? {
        val trimmed = reason?.trim()?.takeIf(String::isNotEmpty)
        require(trimmed == null || trimmed.length <= MAX_REASON) { "A reason has at most 2000 characters." }
        return trimmed
    }

    private companion object {
        const val MAX_REASON = 2000
    }
}
