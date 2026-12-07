package it.pieper.moneylog.auth.security

import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Limits what is done to one account, whatever address the requests come from: the limits per
 * client address in [AuthRateLimitFilter] do not stop a password being guessed, or a mailbox being
 * filled, from many addresses. Counted in memory, so per instance and until the next start.
 */
@Component
class AccountThrottle {
    private val failedLogins = SlidingWindow(20, Duration.ofMinutes(15))
    private val mails = SlidingWindow(5, Duration.ofHours(1))

    /** Whether too many wrong passwords were tried for [login] lately; then the right one is refused as well. */
    fun loginBlocked(login: String): Boolean = failedLogins.full(key(login))

    fun loginFailed(login: String) {
        failedLogins.record(key(login))
    }

    fun loginSucceeded(login: String) {
        failedLogins.clear(key(login))
    }

    /** Whether one more email nobody signed in for may go to [address], and counts it. */
    fun mayMail(address: String): Boolean = mails.record(key(address))

    /** Forgets everything counted, e.g. between tests. */
    fun reset() {
        failedLogins.reset()
        mails.reset()
    }

    // Names and addresses are compared without case; what is longer than either can be names no account.
    private fun key(value: String) = value.trim().lowercase().take(MAX_KEY_LENGTH)

    private companion object {
        const val MAX_KEY_LENGTH = 255
    }
}
