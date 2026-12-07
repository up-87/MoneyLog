package it.pieper.moneylog.auth.api

import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.Role
import it.pieper.moneylog.auth.persistence.UserRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccountAdminSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var users: UserRepository

    init {
        test("the administrator names moderators, who see every account and delete ordinary ones") {
            val suffix = UUID.randomUUID().toString().take(8)
            val admin = users.findByUsernameIgnoreCase("admin")!!.id
            val moderator = userStore.create("mod$suffix", "mod$suffix@example.test", "correct horse battery staple").id
            val colleague = userStore.create("colleague$suffix", "colleague$suffix@example.test", "correct horse battery staple").id
            val member = userStore.create("member$suffix", "member$suffix@example.test", "correct horse battery staple").id

            // Ordinary accounts see nothing of the others.
            mockMvc.perform(get("/api/admin/users").with(jwtFor(member))).andExpect(status().isForbidden)
            role(member, moderator, Role.MODERATOR).andExpect(status().isForbidden)

            role(admin, moderator, Role.MODERATOR).andExpect(status().isOk)
                .andExpect { it.response.contentAsString shouldContain "\"role\":\"MODERATOR\"" }
            role(admin, colleague, Role.MODERATOR).andExpect(status().isOk)
            role(admin, admin, Role.USER).andExpect(status().isBadRequest)
            // Only the administrator names moderators.
            role(moderator, member, Role.MODERATOR).andExpect(status().isForbidden)

            val list = mockMvc.perform(get("/api/admin/users").with(jwtFor(moderator))).andExpect(status().isOk).andReturn().response.contentAsString
            list shouldContain "member$suffix@example.test"
            list shouldContain "\"username\":\"admin\""
            mockMvc.perform(get("/api/hello").with(jwtFor(moderator)))
                .andExpect { it.response.contentAsString shouldContain "\"role\":\"MODERATOR\"" }

            // Moderators delete ordinary accounts, but neither each other nor the administrator.
            remove(moderator, colleague).andExpect(status().isForbidden)
            remove(moderator, admin).andExpect(status().isBadRequest)
            remove(moderator, moderator).andExpect(status().isBadRequest)
            remove(moderator, member).andExpect(status().isOk)
            users.findById(member) shouldBe null
            remove(moderator, member).andExpect(status().isNotFound)

            // The administrator may delete a moderator.
            remove(admin, colleague).andExpect(status().isOk)
            mockMvc.perform(get("/api/admin/users").with(jwtFor(admin))).andReturn().response.contentAsString shouldNotContain "colleague$suffix"
        }
    }

    private fun role(actor: UUID, target: UUID, role: Role) = mockMvc.perform(
        put("/api/admin/users/$target/role").with(jwtFor(actor)).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("""{"role":"$role"}"""),
    )

    private fun remove(actor: UUID, target: UUID) =
        mockMvc.perform(delete("/api/admin/users/$target").with(jwtFor(actor)).with(csrf()))

    private fun jwtFor(userId: UUID) = jwt().jwt { it.subject(userId.toString()) }
}
