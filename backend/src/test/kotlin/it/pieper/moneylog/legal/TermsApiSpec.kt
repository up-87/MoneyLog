package it.pieper.moneylog.legal

import io.kotest.core.extensions.Extension
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import it.pieper.moneylog.Texts
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.jooq.tables.references.INSTALLATION_SETTINGS
import it.pieper.moneylog.jooq.tables.references.TERMS_ACCEPTANCES
import it.pieper.moneylog.jooq.tables.references.TERMS_VERSIONS
import it.pieper.moneylog.settings.InstallationSettings
import it.pieper.moneylog.settings.MailSettings
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TermsApiSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var terms: TermsService
    @Autowired private lateinit var termsMail: TermsMail
    @Autowired private lateinit var settings: InstallationSettings

    private val admin by lazy { users.adminId() }
    private val seed = TermsService.FIRST_VERSION
    private val password = "tricycle-harbor-42"

    /** A new account with a confirmed address, which accepted the terms in force on being created. */
    private fun account(): Pair<UUID, String> {
        val name = "termsapi${UUID.randomUUID().toString().replace("-", "").take(8)}"
        val id = userStore.create(name, "$name@example.test", password).id
        users.markEmailVerified(id)
        return id to name
    }

    /** An account that has not accepted the version in force, which asks for it. */
    private fun accountThatMustAccept(): UUID {
        val (id, _) = account()
        dsl.deleteFrom(TERMS_ACCEPTANCES).where(TERMS_ACCEPTANCES.USER_ID.eq(id)).execute()
        return id
    }

    init {
        afterTest {
            dsl.deleteFrom(TERMS_VERSIONS).where(TERMS_VERSIONS.VERSION.ne(seed.toString())).execute()
        }

        test("a new account accepts the terms in force and is let through") {
            val (id, _) = account()
            mockMvc.perform(get("/api/profile").with(jwtFor(id))).andExpect(status().isOk)
            mockMvc.perform(get("/api/terms/status").with(jwtFor(id))).andExpect(status().isOk).andReturn().json().let {
                it["mustAcceptNow"].booleanValue() shouldBe false
                it["acceptedInForce"].booleanValue() shouldBe true
                it["inForce"]["version"].stringValue() shouldBe seed.toString()
            }
        }

        test("the gate holds back an account that must accept, but lets the terms, the notifications and the account through") {
            val id = accountThatMustAccept()
            mockMvc.perform(get("/api/profile").with(jwtFor(id))).andExpect(status().isForbidden).andReturn().json().let {
                it["error"].stringValue() shouldBe "Please accept the terms of service."
                it["code"].stringValue() shouldBe "TERMS_NOT_ACCEPTED"
            }
            mockMvc.perform(get("/api/hello").with(jwtFor(id))).andExpect(status().isOk)
            mockMvc.perform(get("/api/notifications").with(jwtFor(id))).andExpect(status().isOk)
            mockMvc.perform(get("/api/terms/status").with(jwtFor(id))).andExpect(status().isOk)
                .andReturn().json()["mustAcceptNow"].booleanValue() shouldBe true
            mockMvc.perform(get("/public/terms")).andExpect(status().isOk)
            // Its language and the deletion of its account are not held back either (the wrong password keeps the account).
            mockMvc.perform(
                put("/api/account/language").with(jwtFor(id)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("""{"language":"de"}"""),
            ).andExpect(status().isNoContent)
            mockMvc.perform(
                delete("/api/account").with(jwtFor(id)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("""{"password":"not-the-password"}"""),
            ).andReturn().response.let {
                it.status shouldNotBe 403
                it.contentAsString shouldNotContain "TERMS_NOT_ACCEPTED"
            }

            mockMvc.perform(
                post("/api/terms/$seed/accept").with(jwtFor(id)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("""{"language":"de"}"""),
            ).andExpect(status().isOk).andReturn().json()["mustAcceptNow"].booleanValue() shouldBe false
            mockMvc.perform(get("/api/profile").with(jwtFor(id))).andExpect(status().isOk)
        }

        test("the administrator is never held back") {
            val accepted = dsl.selectFrom(TERMS_ACCEPTANCES).where(TERMS_ACCEPTANCES.USER_ID.eq(admin)).fetch()
            dsl.deleteFrom(TERMS_ACCEPTANCES).where(TERMS_ACCEPTANCES.USER_ID.eq(admin)).execute()
            try {
                mockMvc.perform(get("/api/admin/users").with(jwtFor(admin))).andExpect(status().isOk)
                mockMvc.perform(get("/api/admin/terms").with(jwtFor(admin))).andExpect(status().isOk)
                mockMvc.perform(get("/api/terms/status").with(jwtFor(admin))).andExpect(status().isOk)
                    .andReturn().json()["mustAcceptNow"].booleanValue() shouldBe false
            } finally {
                dsl.batchInsert(accepted.onEach { it.changed(true) }).execute()
            }
        }

        test("the public reads every version and its text, in the language asked for or English") {
            mockMvc.perform(get("/public/terms")).andExpect(status().isOk).andReturn().json()[0]["version"].stringValue() shouldBe seed.toString()
            mockMvc.perform(get("/public/terms/$seed/de")).andExpect(status().isOk).andReturn().json().let {
                it["language"].stringValue() shouldBe "de"
                it["text"].stringValue() shouldContain "# Nutzungsbedingungen"
            }
            mockMvc.perform(get("/public/terms/$seed/fr")).andExpect(status().isOk).andReturn().json()["language"].stringValue() shouldBe "en"
            mockMvc.perform(get("/public/terms/1999-01-01/en")).andExpect(status().isNotFound)
        }

        test("only the administrator manages the terms, which name the server's time and zone") {
            val (member, _) = account()
            mockMvc.perform(get("/api/admin/terms").with(jwtFor(member))).andExpect(status().isForbidden)
            val overview = mockMvc.perform(get("/api/admin/terms").with(jwtFor(admin))).andExpect(status().isOk).andReturn().json()
            overview["zone"].stringValue() shouldBe ZoneId.systemDefault().id
            overview["serverTime"].stringValue() shouldNotBe null
            overview["versions"][0]["version"].stringValue() shouldBe seed.toString()
            overview["versions"][0]["accepted"].intValue() shouldBeGreaterThan 0
            overview["draftLanguages"].toString() shouldContain "\"de\""

            mockMvc.perform(get("/api/admin/terms/$seed/de").with(jwtFor(admin))).andExpect(status().isOk)
                .andReturn().json()["text"].stringValue() shouldContain "# Nutzungsbedingungen"
            mockMvc.perform(get("/api/admin/terms/$seed/fr").with(jwtFor(admin))).andExpect(status().isNotFound)
            mockMvc.perform(get("/api/admin/terms/$seed/de").with(jwtFor(member))).andExpect(status().isForbidden)
        }

        test("the accounts list gives each its standing with the terms and its last sign-in") {
            val (id, name) = account()
            val held = accountThatMustAccept()
            mockMvc.perform(
                post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("""{"username":"$name","password":"$password"}"""),
            ).andExpect(status().isOk)
            val list = mockMvc.perform(get("/api/admin/users").with(jwtFor(admin))).andExpect(status().isOk).andReturn().json()
            val signedIn = list.first { it["id"].stringValue() == id.toString() }
            signedIn["terms"]["state"].stringValue() shouldBe "CURRENT"
            signedIn["terms"]["lastAccepted"].stringValue() shouldBe seed.toString()
            signedIn["lastLoginAt"].isNull shouldBe false
            val other = list.first { it["id"].stringValue() == held.toString() }
            other["terms"]["state"].stringValue() shouldBe "REQUIRED"
            other["lastLoginAt"].isNull shouldBe true
        }

        test("the administrator publishes, withdraws and announces versions") {
            val upcoming = LocalDate.now().plusDays(20)
            val (member, memberName) = account()
            mockMvc.perform(
                post("/api/admin/terms").with(jwtFor(member)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("""{"version":"$upcoming","mustAccept":false}"""),
            ).andExpect(status().isForbidden)
            mockMvc.perform(
                post("/api/admin/terms").with(jwtFor(admin)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("""{"version":"$upcoming","mustAccept":false}"""),
            ).andExpect(status().isOk).andReturn().json()["version"].stringValue() shouldBe upcoming.toString()
            mockMvc.perform(
                post("/api/admin/terms").with(jwtFor(admin)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("""{"version":"${LocalDate.now().minusDays(1)}","mustAccept":false}"""),
            ).andExpect(status().isBadRequest)
            mockMvc.perform(
                post("/api/terms/$upcoming/accept").with(jwtFor(member)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("""{"language":"en"}"""),
            ).andExpect(status().isOk).andReturn().json()["acceptedUpcoming"].booleanValue() shouldBe true
            mockMvc.perform(post("/api/terms/$upcoming/dismiss").with(jwtFor(member)).with(csrf())).andExpect(status().isOk)

            mockMvc.perform(post("/api/admin/terms/$upcoming/announce").with(jwtFor(member)).with(csrf())).andExpect(status().isForbidden)
            // While sending emails is off, nothing is announced.
            mockMvc.perform(post("/api/admin/terms/$upcoming/announce").with(jwtFor(admin)).with(csrf())).andExpect(status().isBadRequest)
                .andReturn().json()["error"].stringValue() shouldBe "Sending emails is off; switch it on in the settings first."
            terms.versions().single { it.version == upcoming }.announcedAt shouldBe null
            settings.updateMail(MailSettings(enabled = true, host = "smtp.invalid", from = "moneylog@example.test"))
            try {
                mockMvc.perform(post("/api/admin/terms/$upcoming/announce").with(jwtFor(admin)).with(csrf())).andExpect(status().isOk)
                    .andReturn().json()["recipients"].intValue() shouldBeGreaterThan 0
            } finally {
                dsl.deleteFrom(INSTALLATION_SETTINGS).execute()
                settings.forget()
            }
            mockMvc.perform(get("/public/terms")).andReturn().json()
                .first { it["version"].stringValue() == upcoming.toString() }["announcedAt"].isNull shouldBe false
            // The email links to that very version, not to the terms in force.
            val announced = terms.versions().single { it.version == upcoming }
            termsMail.mails(announced).single { it.to == "$memberName@example.test" }.let {
                it.text shouldContain "/nutzungsbedingungen?version=$upcoming"
                it.text shouldContain memberName
            }

            mockMvc.perform(post("/api/admin/terms/$upcoming/languages/de").with(jwtFor(admin)).with(csrf())).andExpect(status().isBadRequest)

            mockMvc.perform(delete("/api/admin/terms/$upcoming").with(jwtFor(member)).with(csrf())).andExpect(status().isForbidden)
            mockMvc.perform(delete("/api/admin/terms/$upcoming").with(jwtFor(admin)).with(csrf())).andExpect(status().isOk)
                .andReturn().json()["notified"].intValue() shouldBe 1
            mockMvc.perform(delete("/api/admin/terms/$seed").with(jwtFor(admin)).with(csrf())).andExpect(status().isBadRequest)
        }

        test("the email about a new version has its texts in English and German") {
            for (language in listOf("en", "de")) {
                val subject = Texts.get("mail.termsChanged.subject", language)
                subject shouldNotBe "mail.termsChanged.subject"
                for (body in listOf("mail.termsChanged.mustAccept", "mail.termsChanged.applies")) {
                    val text = Texts.get(body, language, "username" to "anna", "date" to "1. Dezember 2026", "link" to "https://example.test/terms")
                    text shouldContain "anna"
                    text shouldContain "1. Dezember 2026"
                    text shouldContain "https://example.test/terms"
                }
            }
            Texts.get("mail.termsChanged.subject", "de") shouldNotBe Texts.get("mail.termsChanged.subject", "en")
        }
    }

    private fun MvcResult.json(): JsonNode = objectMapper.readTree(response.contentAsString)

    private fun jwtFor(userId: UUID) = jwt().jwt { it.subject(userId.toString()) }
}
