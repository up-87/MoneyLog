package it.pieper.moneylog.auth.application

import it.pieper.moneylog.auth.api.AuthResponse
import it.pieper.moneylog.auth.persistence.RefreshTokenRepository
import it.pieper.moneylog.auth.persistence.User
import it.pieper.moneylog.auth.persistence.UserRepository
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID

@Service
class TokenService(
    private val jwtEncoder: JwtEncoder,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val userRepository: UserRepository,
) {
    companion object {
        const val SESSION_VERSION_CLAIM = "sv"
    }

    data class IssuedTokens(
        val response: AuthResponse,
        val refreshToken: String,
    )

    /** A refreshed session: whose it is and the family its next tokens stay in. */
    data class RefreshedSession(val userId: UUID, val familyId: UUID)

    /** How long after its use a token may come back without ending its session. */
    private val reuseGrace = Duration.ofSeconds(30)
    private val accessTokenLifetime = Duration.ofMinutes(15)
    private val refreshTokenLifetime = Duration.ofDays(30)
    private val random = SecureRandom()

    /** New tokens for [user]; [familyId] is the session they continue, a new one after signing in. */
    @Transactional
    fun issueTokens(user: User, familyId: UUID = UUID.randomUUID()): IssuedTokens {
        val now = Instant.now()
        val accessTokenExpiresAt = now.plus(accessTokenLifetime)
        val accessToken = jwtEncoder.encode(
            JwtEncoderParameters.from(
                JwtClaimsSet.builder()
                    .issuer("moneylog")
                    .issuedAt(now)
                    .expiresAt(accessTokenExpiresAt)
                    .subject(user.id.toString())
                    .claim(SESSION_VERSION_CLAIM, user.sessionVersion)
                    .claim("scope", "USER")
                    .build()
            )
        ).tokenValue

        val refreshToken = generateOpaqueToken()
        refreshTokenRepository.create(user.id, familyId, hash(refreshToken), now.plus(refreshTokenLifetime).atOffset(ZoneOffset.UTC))

        return IssuedTokens(
            response = AuthResponse(
                accessToken = accessToken,
                expiresIn = accessTokenLifetime.seconds,
            ),
            refreshToken = refreshToken,
        )
    }

    /**
     * Consumes a refresh token and returns its user and session, or null when it is unknown, expired
     * or used already. A token that comes back well after it was used was copied, by whoever sends
     * it now or by whoever used it then; which of them is the owner cannot be told, so the session
     * ends for both. Right after its use it is only the slower of two tabs refreshing at once.
     */
    @Transactional
    fun consumeRefreshToken(refreshToken: String): RefreshedSession? {
        val tokenHash = hash(refreshToken)
        val now = Instant.now()
        val token = refreshTokenRepository.consume(tokenHash, now.atOffset(ZoneOffset.UTC))
        if (token == null) {
            val used = refreshTokenRepository.find(tokenHash) ?: return null
            if (used.usedAt?.toInstant()?.isBefore(now.minus(reuseGrace)) == true) refreshTokenRepository.deleteFamily(used.familyId)
            return null
        }
        return RefreshedSession(token.userId, token.familyId).takeIf { token.expiresAt.toInstant().isAfter(now) }
    }

    /** Ends the session the refresh token belongs to; whose it was and its family, if it was one. */
    @Transactional
    fun revokeRefreshToken(refreshToken: String): RefreshedSession? =
        refreshTokenRepository.find(hash(refreshToken))?.let {
            refreshTokenRepository.deleteFamily(it.familyId)
            RefreshedSession(it.userId, it.familyId)
        }

    /**
     * Ends every session: refresh tokens are deleted and outstanding access tokens stop validating.
     * Returns the user with the new session version, for tokens of the session that stays.
     */
    @Transactional
    fun revokeAllSessions(user: User): User {
        refreshTokenRepository.deleteByUserId(user.id)
        return user.copy(sessionVersion = userRepository.incrementSessionVersion(user.id))
    }

    /** A token nobody came back with, e.g. of a browser that was closed for good, goes once it has expired, as do the used ones. */
    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT24H")
    @Transactional
    fun removeExpiredRefreshTokens() {
        refreshTokenRepository.deleteExpired(Instant.now().atOffset(ZoneOffset.UTC))
    }

    private fun generateOpaqueToken(): String {
        val bytes = ByteArray(64)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun hash(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }
}
