package it.pieper.moneylog.auth.security

import it.pieper.moneylog.auth.application.SetupService
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.util.UrlPathHelper

/**
 * Until the administrator has a password, the API answers nothing but the setup itself. Runs
 * before Spring Security, so even public pages wait for the installation to have an owner.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class SetupGateFilter(private val setup: SetupService) : OncePerRequestFilter() {
    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        // Decoded, as the controllers match it: `/%61pi/hello` is no way around the gate.
        val path = UrlPathHelper.defaultInstance.getPathWithinApplication(request)
        return path in OPEN || API_PREFIXES.none(path::startsWith)
    }

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        if (!setup.setupRequired()) return filterChain.doFilter(request, response)
        response.status = HttpStatus.SERVICE_UNAVAILABLE.value()
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.writer.write("""{"error":"MoneyLog has to be set up first.","setupRequired":true}""")
    }

    private companion object {
        val OPEN = setOf("/public/setup", "/auth/setup", "/auth/csrf")
        val API_PREFIXES = listOf("/api/", "/auth/", "/public/")
    }
}
