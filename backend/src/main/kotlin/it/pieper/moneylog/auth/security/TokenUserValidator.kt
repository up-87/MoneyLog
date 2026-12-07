package it.pieper.moneylog.auth.security

import it.pieper.moneylog.auth.application.TokenService
import it.pieper.moneylog.auth.persistence.UserRepository
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Binds an access token to the current state of its account: the user id in the subject must still
 * exist, and the token's session version must be current. A deleted account or "log out other
 * sessions" therefore takes effect immediately, not when tokens expire.
 */
@Component
class TokenUserValidator(private val users: UserRepository) : OAuth2TokenValidator<Jwt> {
    override fun validate(token: Jwt): OAuth2TokenValidatorResult {
        val userId = token.subject?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: return invalid("The token does not identify a user.")
        val user = users.findById(userId)
            ?: return invalid("The account no longer exists.")
        val sessionVersion = (token.getClaim<Any>(TokenService.SESSION_VERSION_CLAIM) as? Number)?.toInt()
        if (sessionVersion != user.sessionVersion) return invalid("The session has been ended.")
        return OAuth2TokenValidatorResult.success()
    }

    private fun invalid(description: String) =
        OAuth2TokenValidatorResult.failure(OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, description, null))
}
