package it.pieper.moneylog.legal

import io.kotest.core.extensions.Extension
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.auth.persistence.Role
import it.pieper.moneylog.jooq.tables.references.LEGAL_NOTICE
import it.pieper.moneylog.settings.InstallationSettings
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.ObjectMapper
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LegalNoticeSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var settings: InstallationSettings

    private val admin by lazy { users.adminId() }

    private fun MockHttpServletRequestBuilder.by(userId: UUID) = with(jwt().jwt { it.subject(userId.toString()) }).with(csrf())

    private fun save(userId: UUID, notice: LegalNotice) = mockMvc.perform(
        put("/api/admin/legal-notice").by(userId).contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(notice)),
    )

    init {
        beforeTest {
            users.deleteAll()
            dsl.deleteFrom(LEGAL_NOTICE).execute()
        }

        test("the administrator fills in the legal notice that everyone reads, and is reminded until it is complete") {
            mockMvc.perform(get("/public/legal-notice")).andExpect(status().isOk)
                .andExpect(jsonPath("$.operatorName").value(""))
                .andExpect(jsonPath("$.contact").isEmpty)
            mockMvc.perform(get("/api/admin/installation").by(admin)).andExpect(status().isOk)
                .andExpect(jsonPath("$.legalNoticeComplete").value(false))
                // Mail is switched off in tests.
                .andExpect(jsonPath("$.mailEnabled").value(false))

            save(admin, LegalNotice(contactEmail = "not-an-address")).andExpect(status().isBadRequest)
            save(admin, LegalNotice(" Erika Mustermann ", "Musterweg 1\n\n 12345 Musterstadt \nDeutschland", "kontakt@example.test", "Host GmbH, Hostweg 2, 54321 Hoststadt"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.complete").value(true))
            mockMvc.perform(get("/public/legal-notice")).andExpect(status().isOk)
                .andExpect(jsonPath("$.operatorName").value("Erika Mustermann"))
                .andExpect(jsonPath("$.address").value("Musterweg 1\n12345 Musterstadt\nDeutschland"))
                // The address goes out in two parts, so harvesters looking for an @ miss it.
                .andExpect(jsonPath("$.contact[0]").value("kontakt"))
                .andExpect(jsonPath("$.contact[1]").value("example.test"))
                .andExpect { it.response.contentAsString.contains('@') shouldBe false }
            mockMvc.perform(get("/api/admin/legal-notice").by(admin)).andExpect(status().isOk)
                .andExpect(jsonPath("$.notice.contactEmail").value("kontakt@example.test"))
            mockMvc.perform(get("/api/admin/installation").by(admin))
                .andExpect(jsonPath("$.legalNoticeComplete").value(true))
        }

        test("the configuration counts until the settings save a legal notice") {
            val configured = LegalNoticeProperties("Erika Mustermann", "Musterweg 1\n 12345 Musterstadt \n", "kontakt@example.test", "Host GmbH")
            val fromConfiguration = LegalNoticeService(dsl, userStore, settings, configured)
            fromConfiguration.notice().notice shouldBe LegalNotice("Erika Mustermann", "Musterweg 1\n12345 Musterstadt", "kontakt@example.test", "Host GmbH")
            fromConfiguration.notice().complete shouldBe true

            save(admin, LegalNotice("Max Mustermann", "Anderer Weg 2", "max@example.test", "Host GmbH")).andExpect(status().isOk)
            fromConfiguration.notice().notice.operatorName shouldBe "Max Mustermann"
        }

        test("only the administrator changes it") {
            userStore.create("moderated", "moderated@example.test", "tricycle-harbor-42")
            val other = users.findByUsernameIgnoreCase("moderated")!!.id
            save(other, LegalNotice("Someone else")).andExpect(status().isForbidden)
            mockMvc.perform(get("/api/admin/installation").by(other)).andExpect(status().isForbidden)
            // Moderators are warned about what the installation lacks too, but cannot change it.
            userStore.changeRole(admin, other, Role.MODERATOR)
            mockMvc.perform(get("/api/admin/installation").by(other)).andExpect(status().isOk)
            save(other, LegalNotice("Someone else")).andExpect(status().isForbidden)
            mockMvc.perform(get("/api/admin/legal-notice").by(other)).andExpect(status().isForbidden)
        }
    }
}
