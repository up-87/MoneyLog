package it.pieper.moneylog.moderation

import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import it.pieper.moneylog.auth.api.RegisterRequest
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.jooq.tables.references.TERMS_ACCEPTANCES
import it.pieper.moneylog.jooq.tables.references.USERS
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.ObjectMapper
import java.util.UUID

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ModerationSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var dsl: DSLContext

    private val admin get() = users.findByUsernameIgnoreCase("admin")!!.id
    private fun suffix() = UUID.randomUUID().toString().take(8)
    private fun account(name: String) = userStore.create(name, "$name@example.test", "correct horse battery staple").id
    private fun jwtFor(userId: UUID) = jwt().jwt { it.subject(userId.toString()) }

    private fun json(body: Any) = objectMapper.writeValueAsString(body)

    private fun register(request: RegisterRequest) =
        mockMvc.perform(post("/auth/register").contentType(APPLICATION_JSON).content(json(request)))

    private fun log(actor: UUID, query: String) =
        mockMvc.perform(get("/api/admin/activity?$query").with(jwtFor(actor))).andReturn().response.contentAsString

    init {
        test("registering needs the terms accepted and stores the version and language") {
            val name = "terms${suffix()}"
            register(RegisterRequest(name, "$name@example.test", "tricycle-harbor-42")).andExpect(status().isBadRequest)
            mockMvc.perform(
                post("/auth/register").header("Accept-Language", "de").contentType(APPLICATION_JSON)
                    .content(json(RegisterRequest(name, "$name@example.test", "tricycle-harbor-42", acceptedTerms = true))),
            ).andExpect(status().isCreated)
            val row = dsl.selectFrom(USERS).where(USERS.USERNAME.eq(name)).fetchSingle()
            row.language shouldBe "de"
            val accepted = dsl.selectFrom(TERMS_ACCEPTANCES).where(TERMS_ACCEPTANCES.USER_ID.eq(row.id)).fetchSingle()
            accepted.version shouldBe "2026-10-30"
            accepted.language shouldBe "de"
        }

        test("a blocked address cannot register or be changed to, and existing accounts stay") {
            val tag = suffix()
            val existing = account("old$tag")
            val staff = account("mod$tag")
            userStore.changeRole(admin, staff, it.pieper.moneylog.auth.persistence.Role.MODERATOR)
            val member = account("member$tag")
            mockMvc.perform(post("/api/admin/email-blocks").with(jwtFor(member)).with(csrf()).contentType(APPLICATION_JSON).content(json(EmailBlockRequest("*@$tag.test"))))
                .andExpect(status().isForbidden)
            val added = mockMvc.perform(
                post("/api/admin/email-blocks").with(jwtFor(staff)).with(csrf()).contentType(APPLICATION_JSON)
                    .content(json(EmailBlockRequest("*@$tag.test", "spam"))),
            ).andExpect(status().isCreated).andReturn().response.contentAsString
            added shouldContain "\"pattern\":\"*@$tag.test\""

            val blocked = register(RegisterRequest("new$tag", "New@$tag.test", "tricycle-harbor-42", acceptedTerms = true))
                .andExpect(status().isBadRequest).andReturn().response.contentAsString
            blocked shouldContain "cannot be used"
            users.findById(existing)!!.email shouldBe "old$tag@example.test"
            mockMvc.perform(
                put("/api/account/email").with(jwtFor(member)).with(csrf()).contentType(APPLICATION_JSON)
                    .content(json(mapOf("email" to "moved@$tag.test", "password" to "correct horse battery staple"))),
            ).andExpect(status().isBadRequest)
        }

        test("deleting an account can block its address, and the log loses the name of who deletes themselves") {
            val tag = suffix()
            val target = account("gone$tag")
            mockMvc.perform(
                delete("/api/admin/users/$target").with(jwtFor(admin)).with(csrf()).contentType(APPLICATION_JSON)
                    .content(json(DeleteAccountAsStaffRequest(sendEmail = true, reason = "Spam", blockPattern = "gone$tag*@example.test"))),
            ).andExpect(status().isOk)
            users.findById(target) shouldBe null
            register(RegisterRequest("back$tag", "gone${tag}2@example.test", "tricycle-harbor-42", acceptedTerms = true)).andExpect(status().isBadRequest)
            log(admin, "action=EMAIL_BLOCK_ADDED&q=gone$tag") shouldContain "gone$tag*@example.test"
            log(admin, "action=ACCOUNT_DELETED&q=gone$tag") shouldContain "gone$tag"

            // A pattern that cannot work undoes nothing and deletes nothing.
            val kept = account("kept$tag")
            mockMvc.perform(
                delete("/api/admin/users/$kept").with(jwtFor(admin)).with(csrf()).contentType(APPLICATION_JSON)
                    .content(json(DeleteAccountAsStaffRequest(blockPattern = "*"))),
            ).andExpect(status().isBadRequest)
            (users.findById(kept) != null) shouldBe true

            // Registering logs the account under its name.
            register(RegisterRequest("self$tag", "self$tag@example.test", "tricycle-harbor-42", acceptedTerms = true)).andExpect(status().isCreated)
            val own = users.findByUsernameIgnoreCase("self$tag")!!.id
            log(admin, "action=ACCOUNT_CREATED&q=self$tag") shouldContain "self$tag"
            userStore.deleteAccount(own, "tricycle-harbor-42")
            log(admin, "action=ACCOUNT_CREATED&q=self$tag") shouldNotContain "self$tag"
            log(admin, "action=ACCOUNT_DELETED") shouldContain own.toString()
        }

        test("the language chosen is stored for later emails") {
            val user = account("lang${suffix()}")
            mockMvc.perform(put("/api/account/language").with(jwtFor(user)).with(csrf()).contentType(APPLICATION_JSON).content(json(mapOf("language" to "de"))))
                .andExpect(status().isNoContent)
            users.findById(user)!!.language shouldBe "de"
            mockMvc.perform(put("/api/account/language").with(jwtFor(user)).with(csrf()).contentType(APPLICATION_JSON).content(json(mapOf("language" to "fr"))))
                .andExpect(status().isBadRequest)
        }
    }
}
