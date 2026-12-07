package it.pieper.moneylog.auth.api

import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import it.pieper.moneylog.auth.persistence.Role
import it.pieper.moneylog.jooq.tables.references.USERS
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.ObjectMapper
import java.net.URI

/** A fresh installation: the administrator has no password, so this context does not set one on startup. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = ["moneylog.setup.admin-password="])
class SetupSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var dsl: DSLContext

    init {
        test("nothing but the setup works until the administrator has a password and a confirmed address") {
            dsl.update(USERS).setNull(USERS.PASSWORD_HASH).setNull(USERS.EMAIL).setNull(USERS.EMAIL_VERIFIED_AT)
                .where(USERS.ROLE.eq(Role.ADMIN)).execute()

            mockMvc.perform(get("/public/setup")).andExpect(status().isOk)
                .andExpect { it.response.contentAsString shouldBe """{"setupRequired":true}""" }
            mockMvc.perform(get("/public/terms")).andExpect(status().isServiceUnavailable)
            // Nor under another spelling of the path.
            mockMvc.perform(get(URI.create("/%70ublic/terms"))).andExpect(status().isServiceUnavailable)
            postJson("/auth/register", RegisterRequest("early", "early@example.com", "tricycle-harbor-42", acceptedTerms = true))
                .andExpect(status().isServiceUnavailable)
            postJson("/auth/login", LoginRequest("admin", "")).andExpect(status().isServiceUnavailable)

            postJson("/auth/setup", SetupRequest("short", "owner@example.com")).andExpect(status().isBadRequest)
            postJson("/auth/setup", SetupRequest("administrator-password", "not-an-address")).andExpect(status().isBadRequest)
            val setUp = postJson("/auth/setup", SetupRequest("administrator-password", " Owner@Example.com "))
                .andExpect(status().isCreated).andReturn()
            setUp.response.getCookie(AuthCookieService.REFRESH_COOKIE) shouldBe null
            val pending = objectMapper.readValue(setUp.response.contentAsString, EmailVerificationResponse::class.java)
            pending.username shouldBe "admin"
            pending.email shouldBe "owner@example.com"
            // Mail is switched off in tests, so the code comes back for the page to show.
            val code = pending.verificationCode.shouldNotBeNull()

            // Once set up, the page cannot be used to take the account over.
            postJson("/auth/setup", SetupRequest("another-password", "thief@example.com")).andExpect(status().isConflict)
            mockMvc.perform(get("/public/setup"))
                .andExpect { it.response.contentAsString shouldBe """{"setupRequired":false}""" }
            // Like a new account, the administrator signs in only once the address is confirmed.
            postJson("/auth/login", LoginRequest("admin", "administrator-password")).andExpect(status().isForbidden)
            val confirmed = objectMapper.readValue(
                postJson("/auth/login", LoginRequest("admin", "administrator-password")).andReturn().response.contentAsString,
                EmailVerificationResponse::class.java,
            ).verificationCode.shouldNotBeNull()
            postJson("/auth/verify-email", VerifyEmailRequest("admin", code)).andExpect(status().isBadRequest)
            val verified = postJson("/auth/verify-email", VerifyEmailRequest("owner@example.com", confirmed))
                .andExpect(status().isOk).andReturn()
            val token = objectMapper.readValue(verified.response.contentAsString, AuthResponse::class.java).accessToken
            mockMvc.perform(get("/api/hello").header("Authorization", "Bearer $token"))
                .andExpect(status().isOk)
                .andExpect { it.response.contentAsString.contains("\"admin\":true") shouldBe true }
            postJson("/auth/login", LoginRequest("owner@example.com", "administrator-password")).andExpect(status().isOk)

            mockMvc.perform(
                delete("/api/account").with(csrf())
                    .header("Authorization", "Bearer $token")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(DeleteAccountRequest("administrator-password"))),
            ).andExpect(status().isBadRequest)
            // Nor renamed: it keeps the name the installation gave it.
            mockMvc.perform(
                put("/api/account/username").with(csrf())
                    .header("Authorization", "Bearer $token")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(ChangeUsernameRequest("boss", "administrator-password"))),
            ).andExpect(status().isBadRequest)
            postJson("/auth/login", LoginRequest("admin", "administrator-password")).andExpect(status().isOk)
        }
    }

    private fun postJson(path: String, body: Any) =
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
}
