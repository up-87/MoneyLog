package it.pieper.moneylog.auth.api

import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import it.pieper.moneylog.auth.application.EmailVerificationService
import it.pieper.moneylog.auth.persistence.Role
import it.pieper.moneylog.jooq.tables.references.USERS
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.ObjectMapper

/**
 * A fresh installation as it runs in production: it sends no emails yet and shows no codes on
 * screen. A context of its own, as an installation that was set up once stays set up.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = ["moneylog.setup.admin-password=", "moneylog.setup.admin-email="])
class SetupWithoutMailSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var emailVerification: EmailVerificationService

    init {
        test("the administrator's address is taken as confirmed and the setup signs in, as nothing could confirm it") {
            dsl.update(USERS).setNull(USERS.PASSWORD_HASH).setNull(USERS.EMAIL).setNull(USERS.EMAIL_VERIFIED_AT)
                .where(USERS.ROLE.eq(Role.ADMIN)).execute()
            emailVerification.codesOnScreen = false
            try {
                val setUp = postJson("/auth/setup", SetupRequest("administrator-password", "owner@example.com"))
                    .andExpect(status().isCreated).andReturn()
                setUp.response.getCookie(AuthCookieService.REFRESH_COOKIE).shouldNotBeNull()
                val token = objectMapper.readValue(setUp.response.contentAsString, AuthResponse::class.java).accessToken
                mockMvc.perform(get("/api/hello").header("Authorization", "Bearer $token"))
                    .andExpect(status().isOk)
                    .andExpect { it.response.contentAsString.contains("\"admin\":true") shouldBe true }
                postJson("/auth/login", LoginRequest("owner@example.com", "administrator-password")).andExpect(status().isOk)
                // Everybody else waits until the administrator set up sending emails.
                postJson("/auth/register", RegisterRequest("early", "early@example.com", "tricycle-harbor-42", acceptedTerms = true))
                    .andExpect(status().isBadRequest)
            } finally {
                emailVerification.codesOnScreen = true
            }
        }
    }

    private fun postJson(path: String, body: Any) =
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
}
