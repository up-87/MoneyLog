package it.pieper.moneylog.auth.persistence

import it.pieper.moneylog.jooq.tables.references.REFRESH_TOKENS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** A refresh token as stored: whose it is, the session it belongs to, and whether it was exchanged already. */
data class RefreshToken(val userId: UUID, val familyId: UUID, val expiresAt: OffsetDateTime, val usedAt: OffsetDateTime?)

/** Refresh tokens, stored only as hashes. */
@Repository
class RefreshTokenRepository(private val dsl: DSLContext) {
    fun create(userId: UUID, familyId: UUID, tokenHash: String, expiresAt: OffsetDateTime) {
        dsl.insertInto(REFRESH_TOKENS)
            .set(REFRESH_TOKENS.ID, UUID.randomUUID())
            .set(REFRESH_TOKENS.USER_ID, userId)
            .set(REFRESH_TOKENS.FAMILY_ID, familyId)
            .set(REFRESH_TOKENS.TOKEN_HASH, tokenHash)
            .set(REFRESH_TOKENS.EXPIRES_AT, expiresAt)
            .set(REFRESH_TOKENS.CREATED_AT, OffsetDateTime.now(ZoneOffset.UTC))
            .execute()
    }

    /**
     * Marks the token as used and returns it, or null when there is no such token or it was used
     * before: of two requests with the same token only one gets it. The token stays, so that it is
     * recognized when it comes back.
     */
    fun consume(tokenHash: String, now: OffsetDateTime): RefreshToken? =
        dsl.update(REFRESH_TOKENS)
            .set(REFRESH_TOKENS.USED_AT, now)
            .where(REFRESH_TOKENS.TOKEN_HASH.eq(tokenHash), REFRESH_TOKENS.USED_AT.isNull)
            .returning(REFRESH_TOKENS.USER_ID, REFRESH_TOKENS.FAMILY_ID, REFRESH_TOKENS.EXPIRES_AT)
            .fetchOne()
            ?.let { RefreshToken(it[REFRESH_TOKENS.USER_ID]!!, it[REFRESH_TOKENS.FAMILY_ID]!!, it[REFRESH_TOKENS.EXPIRES_AT]!!, now) }

    fun find(tokenHash: String): RefreshToken? =
        dsl.select(REFRESH_TOKENS.USER_ID, REFRESH_TOKENS.FAMILY_ID, REFRESH_TOKENS.EXPIRES_AT, REFRESH_TOKENS.USED_AT)
            .from(REFRESH_TOKENS)
            .where(REFRESH_TOKENS.TOKEN_HASH.eq(tokenHash))
            .fetchOne { RefreshToken(it.value1()!!, it.value2()!!, it.value3()!!, it.value4()) }

    /** Ends a session: its current token and the used ones before it. */
    fun deleteFamily(familyId: UUID) {
        dsl.deleteFrom(REFRESH_TOKENS).where(REFRESH_TOKENS.FAMILY_ID.eq(familyId)).execute()
    }

    fun deleteByUserId(userId: UUID) {
        dsl.deleteFrom(REFRESH_TOKENS).where(REFRESH_TOKENS.USER_ID.eq(userId)).execute()
    }

    fun deleteExpired(now: OffsetDateTime) {
        dsl.deleteFrom(REFRESH_TOKENS).where(REFRESH_TOKENS.EXPIRES_AT.lt(now)).execute()
    }

    fun deleteAll() {
        dsl.deleteFrom(REFRESH_TOKENS).execute()
    }
}
