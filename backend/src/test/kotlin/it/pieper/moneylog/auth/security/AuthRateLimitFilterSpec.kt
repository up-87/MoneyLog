package it.pieper.moneylog.auth.security

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

class AuthRateLimitFilterSpec : FunSpec({
    test("joining with the sister app's account is limited per address like signing in, since each try is a password there") {
        val filter = AuthRateLimitFilter()
        val statuses = (1..11).map {
            val request = MockHttpServletRequest("POST", "/api/peer/link").apply { remoteAddr = "203.0.113.7" }
            val response = MockHttpServletResponse()
            filter.doFilter(request, response, MockFilterChain())
            response.status
        }
        statuses.take(10).distinct() shouldBe listOf(200)
        statuses.last() shouldBe 429
    }
})
