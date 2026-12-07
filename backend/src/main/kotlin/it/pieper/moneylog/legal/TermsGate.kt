package it.pieper.moneylog.legal

import it.pieper.moneylog.auth.security.userId
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.server.PathContainer
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.util.pattern.PathPattern
import org.springframework.web.util.pattern.PathPatternParser

/**
 * Holds back an account that must accept the terms of service before going on: the API answers it
 * only with the terms, its notifications, its language and the deletion of its account until it
 * accepted them. The administrator is never held back; signing in and the public pages are not
 * part of the API.
 */
@Component
class TermsGate(private val terms: TermsService) : HandlerInterceptor {
    override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        val jwt = SecurityContextHolder.getContext().authentication?.principal as? Jwt ?: return true
        val path = PathContainer.parsePath(request.requestURI)
        val method = HttpMethod.valueOf(request.method)
        if (OPEN.any { (pattern, methods) -> (methods.isEmpty() || method in methods) && pattern.matches(path) }) return true
        if (terms.mustAcceptNow(jwt.userId())) throw TermsNotAcceptedException()
        return true
    }

    private companion object {
        /** Each pattern with the methods it lets through; none named means every method. */
        val OPEN: List<Pair<PathPattern, Set<HttpMethod>>> = listOf(
            "/api/hello" to emptySet(),
            "/api/terms/**" to emptySet(),
            "/api/account" to setOf(HttpMethod.DELETE),
            "/api/account/language" to emptySet(),
            "/api/notifications" to setOf(HttpMethod.GET),
        ).map { (pattern, methods) -> PathPatternParser.defaultInstance.parse(pattern) to methods }
    }
}

/** The account must accept the terms of service before going on. */
class TermsNotAcceptedException : RuntimeException("Please accept the terms of service.")

/** Answers a held-back account with the message and a code the pages tell it by, to show the terms. */
@RestControllerAdvice
class TermsNotAcceptedHandler {
    @ExceptionHandler(TermsNotAcceptedException::class)
    fun notAccepted(exception: TermsNotAcceptedException): ResponseEntity<Map<String, String>> =
        ResponseEntity.status(HttpStatus.FORBIDDEN).body(mapOf("error" to exception.message!!, "code" to TERMS_NOT_ACCEPTED))

    private companion object {
        const val TERMS_NOT_ACCEPTED = "TERMS_NOT_ACCEPTED"
    }
}
