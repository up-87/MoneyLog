package it.pieper.moneylog.auth.api

import com.nimbusds.jose.jwk.RSAKey
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.User
import jakarta.servlet.http.HttpServletRequest
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.http.ResponseCookie
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Browsers an account signed in with before. Too many wrong passwords block an account's sign-in
 * for everyone, and anyone can type them for a name they know; a browser this account signed in
 * with still gets in with the right password then, so whoever locks an account out does not lock
 * out its owner. The cookie names the account and when it expires, signed by MoneyLog, and is good
 * only while the account's sessions are: "log out other sessions" and a new password end it too.
 */
@Component
class TrustedDevices(rsaKey: RSAKey, private val users: UserStore, environment: Environment) {
    private val secure = !environment.acceptsProfiles(Profiles.of("dev", "test"))

    // A key of its own, derived from the signing key, which is secret and kept already.
    private val key = SecretKeySpec(
        MessageDigest.getInstance("SHA-256").digest("moneylog-trusted-device:".toByteArray() + rsaKey.toRSAPrivateKey().encoded),
        ALGORITHM,
    )

    fun cookie(user: User): ResponseCookie {
        val expires = Instant.now().plus(VALIDITY).epochSecond
        val payload = "${user.id}.$expires"
        return cookie("$payload.${signature(payload, user.sessionVersion)}", VALIDITY)
    }

    fun clear(): ResponseCookie = cookie("", Duration.ZERO)

    /** Whether this browser signed in before as the account [login] names, by its name or its email address. */
    fun recognizes(request: HttpServletRequest, login: String): Boolean {
        val value = request.cookies?.firstOrNull { it.name == COOKIE }?.value ?: return false
        val parts = value.split('.')
        if (parts.size != 3) return false
        val userId = runCatching { UUID.fromString(parts[0]) }.getOrNull() ?: return false
        val expires = parts[1].toLongOrNull()?.takeIf { it > Instant.now().epochSecond } ?: return false
        val user = users.findById(userId) ?: return false
        val expected = signature("$userId.$expires", user.sessionVersion)
        if (!MessageDigest.isEqual(expected.toByteArray(), parts[2].toByteArray())) return false
        val name = login.trim()
        return user.username.equals(name, ignoreCase = true) || user.email?.equals(name, ignoreCase = true) == true
    }

    private fun signature(payload: String, sessionVersion: Int): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(
            Mac.getInstance(ALGORITHM).apply { init(key) }.doFinal("$payload.$sessionVersion".toByteArray()),
        )

    private fun cookie(value: String, maxAge: Duration): ResponseCookie =
        ResponseCookie.from(COOKIE, value)
            .httpOnly(true)
            .secure(secure)
            .sameSite("Strict")
            .path("/auth/login")
            .maxAge(maxAge)
            .build()

    companion object {
        const val COOKIE = "MONEYLOG_DEVICE"
        private const val ALGORITHM = "HmacSHA256"
        private val VALIDITY: Duration = Duration.ofDays(180)
    }
}
