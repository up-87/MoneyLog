package it.pieper.moneylog.auth.security

import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.legal.TermsGate
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.server.PathContainer
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Component
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.util.pattern.PathPattern
import org.springframework.web.util.pattern.PathPatternParser
import java.util.UUID

/**
 * The administrator only manages the installation: it keeps nothing of its own, not even a
 * profile. Its name can never change and its account is never deleted, so anything it recorded
 * would stay under "admin" for good. Everyday use belongs in an ordinary account.
 */
@Component
class AdministratorKeepsNothing(private val users: UserRepository) : HandlerInterceptor {
    private val adminId: UUID by lazy { users.adminId() }

    override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        val jwt = SecurityContextHolder.getContext().authentication?.principal as? Jwt ?: return true
        if (jwt.userId() != adminId) return true
        val path = PathContainer.parsePath(request.requestURI)
        val method = HttpMethod.valueOf(request.method)
        if (PERSONAL.any { (pattern, methods) -> (methods.isEmpty() || method in methods) && pattern.matches(path) }) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "The administrator keeps nothing of its own.")
        }
        return true
    }

    private companion object {
        /** Each pattern with the methods it covers; none named means every method. */
        val PERSONAL: List<Pair<PathPattern, Set<HttpMethod>>> = listOf(
            "/api/profile" to emptySet<HttpMethod>(),
            "/api/money/**" to emptySet(),
        ).map { (pattern, methods) -> PathPatternParser.defaultInstance.parse(pattern) to methods }
    }
}

/** Holds back, for the whole API, what the administrator keeps no part in and accounts that must accept the terms. */
@Configuration
class AdministratorKeepsNothingConfiguration(
    private val interceptor: AdministratorKeepsNothing,
    private val terms: TermsGate,
) : WebMvcConfigurer {
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(interceptor).addPathPatterns("/api/**")
        registry.addInterceptor(terms).addPathPatterns("/api/**")
    }
}
