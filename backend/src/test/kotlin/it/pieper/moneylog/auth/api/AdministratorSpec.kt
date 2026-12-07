package it.pieper.moneylog.auth.api

import io.kotest.core.extensions.Extension
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import it.pieper.moneylog.auth.persistence.UserRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType as HttpMediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.ObjectMapper
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdministratorSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var users: UserRepository

    private val admin by lazy { users.adminId() }

    private fun MockHttpServletRequestBuilder.by(userId: UUID) = with(jwt().jwt { it.subject(userId.toString()) }).with(csrf())

    init {
        beforeTest { users.deleteAll() }

        test("the administrator looks after the accounts and keeps nothing of its own") {
            mockMvc.perform(get("/api/admin/users").by(admin)).andExpect(status().isOk)
            mockMvc.perform(get("/api/profile").by(admin)).andExpect(status().isForbidden)
                .andExpect(jsonPath("$.error").value("The administrator keeps nothing of its own."))
        }

        test("the administrator changes its email address like everyone else") {
            val change = objectMapper.writeValueAsString(ChangeEmailRequest("owner@example.test", "administrator-password"))
            mockMvc.perform(put("/api/account/email").by(admin).contentType(HttpMediaType.APPLICATION_JSON).content(change))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.pendingEmail").value("owner@example.test"))
            mockMvc.perform(delete("/api/account/email/pending").by(admin)).andExpect(status().isOk)
        }
    }
}
