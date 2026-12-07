package it.pieper.moneylog.auth.persistence

import it.pieper.moneylog.jooq.tables.references.EMAIL_VERIFICATIONS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** What a code confirms; an account has at most one pending code of each. */
enum class VerificationPurpose {
    /** The account's email address: a new account's first one, or the new one it changes to. */
    EMAIL,
    /** That the owner of a forgotten password may set a new one. */
    PASSWORD_RESET,
}

/**
 * A pending email confirmation: the hash of the code, when it was made, when it expires and how often it was mistyped.
 * [newEmail] is the address a confirmed account changes to; it is null for a new account's first one.
 */
data class EmailVerification(
    val codeHash: String,
    val expiresAt: OffsetDateTime,
    val failedAttempts: Int,
    val newEmail: String? = null,
    val createdAt: OffsetDateTime,
)

@Repository
class EmailVerificationRepository(private val dsl: DSLContext) {
    /** Starts over with a new code; an earlier one of the same purpose, and the address it was for, stop working. */
    fun replace(
        userId: UUID,
        codeHash: String,
        expiresAt: OffsetDateTime,
        newEmail: String? = null,
        purpose: VerificationPurpose = VerificationPurpose.EMAIL,
    ) {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        dsl.insertInto(EMAIL_VERIFICATIONS)
            .set(EMAIL_VERIFICATIONS.USER_ID, userId)
            .set(EMAIL_VERIFICATIONS.PURPOSE, purpose)
            .set(EMAIL_VERIFICATIONS.CODE_HASH, codeHash)
            .set(EMAIL_VERIFICATIONS.NEW_EMAIL, newEmail)
            .set(EMAIL_VERIFICATIONS.EXPIRES_AT, expiresAt)
            .set(EMAIL_VERIFICATIONS.FAILED_ATTEMPTS, 0)
            .set(EMAIL_VERIFICATIONS.CREATED_AT, now)
            .onConflict(EMAIL_VERIFICATIONS.USER_ID, EMAIL_VERIFICATIONS.PURPOSE).doUpdate()
            .set(EMAIL_VERIFICATIONS.CODE_HASH, codeHash)
            .set(EMAIL_VERIFICATIONS.NEW_EMAIL, newEmail)
            .set(EMAIL_VERIFICATIONS.EXPIRES_AT, expiresAt)
            .set(EMAIL_VERIFICATIONS.FAILED_ATTEMPTS, 0)
            .set(EMAIL_VERIFICATIONS.CREATED_AT, now)
            .execute()
    }

    fun find(userId: UUID, purpose: VerificationPurpose = VerificationPurpose.EMAIL): EmailVerification? =
        dsl.selectFrom(EMAIL_VERIFICATIONS)
            .where(EMAIL_VERIFICATIONS.USER_ID.eq(userId), EMAIL_VERIFICATIONS.PURPOSE.eq(purpose))
            .fetchOne { EmailVerification(it.codeHash, it.expiresAt, it.failedAttempts!!, it.newEmail, it.createdAt) }

    fun recordFailedAttempt(userId: UUID, purpose: VerificationPurpose = VerificationPurpose.EMAIL) {
        dsl.update(EMAIL_VERIFICATIONS)
            .set(EMAIL_VERIFICATIONS.FAILED_ATTEMPTS, EMAIL_VERIFICATIONS.FAILED_ATTEMPTS.plus(1))
            .where(EMAIL_VERIFICATIONS.USER_ID.eq(userId), EMAIL_VERIFICATIONS.PURPOSE.eq(purpose))
            .execute()
    }

    fun delete(userId: UUID, purpose: VerificationPurpose = VerificationPurpose.EMAIL) {
        dsl.deleteFrom(EMAIL_VERIFICATIONS)
            .where(EMAIL_VERIFICATIONS.USER_ID.eq(userId), EMAIL_VERIFICATIONS.PURPOSE.eq(purpose))
            .execute()
    }
}
