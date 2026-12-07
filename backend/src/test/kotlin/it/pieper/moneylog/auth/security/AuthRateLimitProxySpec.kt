package it.pieper.moneylog.auth.security

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.core.env.Environment
import org.springframework.test.context.ActiveProfiles
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(AuthRateLimitProxySpec.RateLimitConfiguration::class)
class AuthRateLimitProxySpec : BehaviorSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var environment: Environment

    @TestConfiguration
    class RateLimitConfiguration {
        // The filter is disabled in the test profile; register it explicitly for this spec.
        @Bean
        fun authRateLimitFilter() = AuthRateLimitFilter()
    }

    private val client = HttpClient.newHttpClient()

    // A name of its own for each client: wrong passwords are also counted per account.
    private fun login(forwardedFor: String, path: String = "/auth/login"): Int {
        val port = environment.getRequiredProperty("local.server.port")
        val request = HttpRequest.newBuilder(URI.create("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .header("X-Forwarded-For", forwardedFor)
            .POST(HttpRequest.BodyPublishers.ofString("""{"username":"nobody-$forwardedFor","password":"wrong-password"}"""))
            .build()
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
    }

    init {
        given("requests that all arrive through the same reverse proxy") {
            `when`("one client exhausts its login attempts") {
                then("only that client is limited, not every client behind the proxy") {
                    repeat(10) { login("203.0.113.10") shouldBe 401 }
                    login("203.0.113.10") shouldBe 429

                    login("203.0.113.20") shouldBe 401
                }
            }
            `when`("a client spells the path differently") {
                then("its attempts count all the same") {
                    repeat(10) { login("203.0.113.30", "/auth/logi%6e") shouldBe 401 }
                    login("203.0.113.30", "/auth/logi%6e") shouldBe 429
                    login("203.0.113.30") shouldBe 429
                }
            }
        }
    }
}
