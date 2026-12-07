package it.pieper.moneylog.auth.api

import jakarta.servlet.http.HttpServletRequest
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.http.ResponseCookie
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class AuthCookieService(environment: Environment) {
    private val secure = !environment.acceptsProfiles(Profiles.of("dev", "test"))

    fun refreshToken(request: HttpServletRequest): String? =
        request.cookies?.firstOrNull { it.name == REFRESH_COOKIE }?.value

    fun create(refreshToken: String): ResponseCookie = cookie(refreshToken, Duration.ofDays(30))

    fun clear(): ResponseCookie = cookie("", Duration.ZERO)

    private fun cookie(value: String, maxAge: Duration): ResponseCookie =
        ResponseCookie.from(REFRESH_COOKIE, value)
            .httpOnly(true)
            .secure(secure)
            .sameSite("Strict")
            .path("/auth")
            .maxAge(maxAge)
            .build()

    companion object {
        const val REFRESH_COOKIE = "MONEYLOG_REFRESH"
    }
}
