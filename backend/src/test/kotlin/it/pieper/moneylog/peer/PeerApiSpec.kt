package it.pieper.moneylog.peer

import it.pieper.loglib.federation.AccountLink
import it.pieper.loglib.federation.AccountLinks
import it.pieper.loglib.federation.LinkStatus
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.string.shouldContain
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.UserRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.UUID

@PeerTest
class PeerApiSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var links: AccountLinks
    @Autowired private lateinit var members: FakeMembers

    private val password = "correct horse battery staple"

    private fun name() = "a" + UUID.randomUUID().toString().replace("-", "").take(12)

    private fun jwtFor(id: UUID) = jwt().jwt { it.subject(id.toString()) }

    init {
        beforeTest { members.reset() }

        test("the registration form learns of the members and where their terms are") {
            mockMvc.perform(get("/public/peer")).andExpect(status().isOk).andReturn().response.contentAsString.let {
                it shouldContain "\"enabled\":true"
                it shouldContain "\"peerName\":\"MediaLog\""
                it shouldContain "\"termsUrl\":\"https://medialog.example.test/nutzungsbedingungen\""
                it shouldContain "\"privacyUrl\":\"https://medialog.example.test/impressum\""
                it shouldContain "\"name\":\"PlaceLog\""
                it shouldContain "\"termsUrl\":\"https://placelog.example.test/nutzungsbedingungen\""
            }
        }

        test("the account names every app it is kept in, and how far it has come there") {
            val name = name()
            val user = userStore.create(name, "$name@example.test", password).also { users.markEmailVerified(it.id) }
            links.save(AccountLink(user.id, "MediaLog", LinkStatus.ACTIVE, createdHere = true))
            mockMvc.perform(get("/api/peer").with(jwtFor(user.id))).andExpect(status().isOk).andReturn().response.contentAsString.let {
                it shouldContain """{"name":"MediaLog","url":"https://medialog.example.test","status":"ACTIVE"}"""
                it shouldContain """{"name":"PlaceLog","url":"https://placelog.example.test","status":null}"""
            }
        }
    }
}
