package it.pieper.moneylog.auth.persistence

import it.pieper.moneylog.Gender
import java.time.LocalDate
import java.util.UUID

/**
 * What an account may do beyond its own data. Moderators maintain the shared lists and see and
 * delete ordinary accounts; the administrator, the one built-in account, also names the moderators
 * and may delete them.
 */
enum class Role { USER, MODERATOR, ADMIN }

/** An account as stored in `users`. */
data class User(
    val id: UUID,
    val username: String,
    /** Only the built-in administrator has none, until MoneyLog is set up. */
    val email: String?,
    /** Empty only for the built-in administrator until MoneyLog is set up. */
    val passwordHash: String?,
    val birthDate: LocalDate?,
    val gender: Gender,
    /** Embedded in access tokens; incrementing it invalidates every token issued before. */
    val sessionVersion: Int,
    /** Whether the owner confirmed the email address; only then can the account sign in. */
    val emailVerified: Boolean,
    val role: Role = Role.USER,
    /** The language chosen in MoneyLog, for emails others cause to be sent. */
    val language: String = "en",
    /** The country the user lives in, as an ISO 3166 code. */
    val country: String? = null,
) {
    val admin: Boolean get() = role == Role.ADMIN

    /** Administrator or moderator: maintains the lists and the accounts. */
    val staff: Boolean get() = role != Role.USER
}
