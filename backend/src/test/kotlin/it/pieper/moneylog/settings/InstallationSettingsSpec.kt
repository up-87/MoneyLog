package it.pieper.moneylog.settings

import io.kotest.core.extensions.Extension
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.jooq.tables.references.INSTALLATION_SETTINGS
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.ObjectMapper
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InstallationSettingsSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var settings: InstallationSettings
    @Autowired private lateinit var secrets: SecretCipher

    private val admin by lazy { users.adminId() }

    private fun MockHttpServletRequestBuilder.by(userId: UUID) = with(jwt().jwt { it.subject(userId.toString()) }).with(csrf())

    private fun storedValue(name: String) =
        dsl.select(INSTALLATION_SETTINGS.VALUE).from(INSTALLATION_SETTINGS).where(INSTALLATION_SETTINGS.NAME.eq(name))
            .fetchSingle(INSTALLATION_SETTINGS.VALUE)!!.data()

    private fun MockHttpServletRequestBuilder.json(body: Any) =
        contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body))

    init {
        beforeTest { users.deleteAll() }
        // Other specs share the database and rely on what the test configuration says.
        afterSpec {
            dsl.deleteFrom(INSTALLATION_SETTINGS).execute()
            settings.forget()
        }

        test("sending emails is set up in the settings, and needs a server and a sender to be switched on") {
            mockMvc.perform(get("/api/admin/settings/mail").by(admin)).andExpect(status().isOk)
                .andExpect(jsonPath("$.enabled").value(false))

            mockMvc.perform(put("/api/admin/settings/mail").by(admin).json(MailSettings(enabled = true)))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.error").value("Sending emails needs a mail server and a sender address."))
            mockMvc.perform(put("/api/admin/settings/mail").by(admin).json(MailSettings(linkBaseUrl = "moneylog.example")))
                .andExpect(status().isBadRequest)
            mockMvc.perform(post("/api/admin/settings/mail/test").by(admin).json(MailSettings()))
                .andExpect(status().isBadRequest)

            val saved = MailSettings(host = " smtp.example.test ", port = 465, from = "moneylog@example.test", linkBaseUrl = "https://moneylog.example.test/")
            mockMvc.perform(put("/api/admin/settings/mail").by(admin).json(saved)).andExpect(status().isOk)
                .andExpect(jsonPath("$.host").value("smtp.example.test"))
                .andExpect(jsonPath("$.linkBaseUrl").value("https://moneylog.example.test"))
            settings.mail().port shouldBe 465
            // Mail programs show the sender by name: "MoneyLog noreply" until the administrator names it otherwise.
            settings.mail().sender() shouldBe "MoneyLog noreply <moneylog@example.test>"
            mockMvc.perform(get("/api/admin/settings/mail").by(admin)).andExpect(jsonPath("$.fromName").value("MoneyLog noreply"))
            mockMvc.perform(put("/api/admin/settings/mail").by(admin).json(saved.copy(fromName = " MoneyLog Team "))).andExpect(status().isOk)
            settings.mail().sender() shouldBe "MoneyLog Team <moneylog@example.test>"
            mockMvc.perform(put("/api/admin/settings/mail").by(admin).json(saved.copy(fromName = "")))
            settings.mail().sender() shouldBe "moneylog@example.test"
            mockMvc.perform(put("/api/admin/settings/mail").by(admin).json(saved.copy(fromName = "Two\nLines"))).andExpect(status().isBadRequest)
            // Still switched off, so the administrator is still warned.
            mockMvc.perform(get("/api/admin/installation").by(admin)).andExpect(jsonPath("$.mailEnabled").value(false))
        }

        test("the mail password is written, never answered, and stays when the form sends none") {
            val mail = MailSettings(host = "smtp.example.test", username = "moneylog", password = "smtp-password", from = "moneylog@example.test")
            mockMvc.perform(put("/api/admin/settings/mail").by(admin).json(mail)).andExpect(status().isOk)
                .andExpect(jsonPath("$.password").value(""))
                .andExpect(jsonPath("$.passwordSet").value(true))
            mockMvc.perform(get("/api/admin/settings/mail").by(admin))
                .andExpect(jsonPath("$.password").value(""))
                .andExpect(jsonPath("$.passwordSet").value(true))
            mockMvc.perform(put("/api/admin/settings/mail").by(admin).json(mail.copy(password = "", passwordSet = true, port = 465)))
                .andExpect(status().isOk)
            settings.mail().password shouldBe "smtp-password"
            ("smtp-password" in storedValue("MAIL")) shouldBe false
            // What this installation's key does not open, e.g. a value moved from another field, counts as not set.
            val another = objectMapper.writeValueAsString(secrets.seal("another field", "smtp-password"))
            dsl.execute("UPDATE installation_settings SET value = jsonb_set(value, '{password}', ?::jsonb) WHERE name = 'MAIL'", another)
            settings.forget()
            settings.mail().password shouldBe ""
            mockMvc.perform(get("/api/admin/settings/mail").by(admin)).andExpect(jsonPath("$.passwordSet").value(false))
            mockMvc.perform(put("/api/admin/settings/mail").by(admin).json(mail)).andExpect(status().isOk)
            // A server without a user name has no password either.
            mockMvc.perform(put("/api/admin/settings/mail").by(admin).json(mail.copy(username = "", password = "")))
                .andExpect(jsonPath("$.passwordSet").value(false))
            settings.mail().password shouldBe ""
        }

        test("only the administrator sees and changes them") {
            userStore.create("ordinary", "ordinary@example.test", "tricycle-harbor-42")
            val other = users.findByUsernameIgnoreCase("ordinary")!!.id
            mockMvc.perform(get("/api/admin/settings/mail").by(other)).andExpect(status().isForbidden)
            mockMvc.perform(put("/api/admin/settings/mail").by(other).json(MailSettings())).andExpect(status().isForbidden)
        }
    }
}
