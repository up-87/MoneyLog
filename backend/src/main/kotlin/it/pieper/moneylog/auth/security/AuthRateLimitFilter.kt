package it.pieper.moneylog.auth.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Profile
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.util.UrlPathHelper
import java.time.Duration
import java.time.Instant
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Limits per client address what needs no account: signing in and the like, each on its own, and
 * reading the public pages as a whole, so nobody keeps the server busy with them.
 * What is done to one account from many addresses is [AccountThrottle]'s. Counted in memory, so per
 * instance and until the next start.
 */
@Component
@Profile("!test")
class AuthRateLimitFilter : OncePerRequestFilter() {
    private data class Limit(val attempts: Int, val window: Duration)

    private val attempts = ConcurrentHashMap<String, ArrayDeque<Instant>>()
    private val requestCount = AtomicLong()
    private val limits = mapOf(
        "/auth/login" to Limit(10, Duration.ofMinutes(15)),
        "/auth/register" to Limit(5, Duration.ofHours(1)),
        // Each asks the sister app for a password, as a sign-in does.
        "/auth/login/peer" to Limit(10, Duration.ofMinutes(15)),
        "/auth/register/peer" to Limit(5, Duration.ofHours(1)),
        "/api/peer/link" to Limit(10, Duration.ofMinutes(15)),
        // Few codes per hour, on top of the few attempts each code allows.
        "/auth/verify-email" to Limit(10, Duration.ofHours(1)),
        "/auth/confirm-email" to Limit(10, Duration.ofHours(1)),
        "/auth/verify-email/resend" to Limit(5, Duration.ofHours(1)),
        // Each request sends an email, perhaps to someone else's address.
        "/auth/password-reset" to Limit(5, Duration.ofHours(1)),
        "/auth/password-reset/confirm" to Limit(10, Duration.ofHours(1)),
        "/auth/setup" to Limit(10, Duration.ofMinutes(15)),
        "/auth/refresh" to Limit(60, Duration.ofMinutes(15)),
    )

    // Every page reads several public files, and a household shares an address.
    private val browsing = Limit(600, Duration.ofMinutes(5))

    override fun shouldNotFilter(request: HttpServletRequest): Boolean = limit(request) == null

    private fun limit(request: HttpServletRequest): Pair<String, Limit>? {
        val path = path(request)
        return when (request.method) {
            "POST" -> limits[path]?.let { path to it }
            "GET" -> ("/public/" to browsing).takeIf { path.startsWith("/public/") && UNCOUNTED.none(path::startsWith) }
            else -> null
        }
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val (name, limit) = requireNotNull(limit(request))
        val key = "$name:${request.remoteAddr}"
        val now = Instant.now()
        if (requestCount.incrementAndGet() % CLEANUP_INTERVAL == 0L) cleanup(now)
        val timestamps = attempts.computeIfAbsent(key) { ArrayDeque() }

        val allowed = synchronized(timestamps) {
            val cutoff = now.minus(limit.window)
            while (timestamps.peekFirst()?.isBefore(cutoff) == true) timestamps.removeFirst()
            if (timestamps.size >= limit.attempts) false else {
                timestamps.addLast(now)
                true
            }
        }

        if (!allowed) {
            response.status = 429
            response.contentType = MediaType.APPLICATION_JSON_VALUE
            response.writer.write("{\"error\":\"Too many requests. Please try again later.\"}")
            return
        }
        filterChain.doFilter(request, response)
    }

    /** The path as the controllers match it: decoded, so `/auth/logi%6e` is limited like `/auth/login`. */
    private fun path(request: HttpServletRequest): String = UrlPathHelper.defaultInstance.getPathWithinApplication(request)

    private fun cleanup(now: Instant) {
        val oldestRelevant = now.minus((limits.values + browsing).maxOf(Limit::window))
        attempts.entries.removeIf { (_, timestamps) ->
            synchronized(timestamps) {
                while (timestamps.peekFirst()?.isBefore(oldestRelevant) == true) timestamps.removeFirst()
                timestamps.isEmpty()
            }
        }
    }

    private companion object {
        const val CLEANUP_INTERVAL = 1_024L

        // Every page asks for these two.
        val UNCOUNTED = listOf("/public/setup", "/public/legal-notice")
    }
}
