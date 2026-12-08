package it.pieper.moneylog.peer

import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import it.pieper.loglib.federation.SingleSignOn
import it.pieper.loglib.federation.VerifiedSession
import it.pieper.loglib.peer.PeerEventType
import it.pieper.moneylog.auth.api.AuthCookieService
import it.pieper.moneylog.auth.api.LoginRequest
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.loglib.federation.PeerDelivery
import it.pieper.moneylog.jooq.tables.references.PEER_INBOX
import it.pieper.moneylog.jooq.tables.references.SSO_SESSIONS
import jakarta.servlet.http.Cookie
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.ObjectMapper
import java.util.UUID

/** Signing in once for every app of the federation under the domain example.test. */
@PeerTest
@TestPropertySource(properties = ["moneylog.federation.cookie-domain=example.test"])
class SingleSignOnSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var members: FakeMembers
    @Autowired private lateinit var delivery: PeerDelivery
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var json: ObjectMapper

    private val password = "correct horse battery staple"

    private fun account(): String {
        val name = "s" + UUID.randomUUID().toString().replace("-", "").take(12)
        userStore.create(name, "$name@example.test", password).also { users.markEmailVerified(it.id) }
        return name
    }

    private fun login(name: String): MvcResult =
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(LoginRequest(name, password))))
            .andExpect(status().isOk).andReturn()

    private fun refresh(vararg cookies: Cookie, expected: Int = 200): MvcResult =
        mockMvc.perform(post("/auth/refresh").cookie(*cookies).with(csrf())).andExpect(status().`is`(expected)).andReturn()

    private fun shared(result: MvcResult) = result.response.getCookie(SingleSignOn.SESSION_COOKIE)
    private fun own(result: MvcResult) = result.response.getCookie(AuthCookieService.REFRESH_COOKIE).shouldNotBeNull()

    private var seq = 0L

    init {
        beforeTest { members.reset() }

        test("signing in sets the cookie for the domain, which opens a session where the browser has none") {
            val signedIn = login(account())
            val cookie = shared(signedIn).shouldNotBeNull()
            cookie.value shouldStartWith "MoneyLog~"
            cookie.domain shouldBe "example.test"
            cookie.path shouldBe "/auth"
            cookie.isHttpOnly shouldBe true
            signedIn.response.getHeaders(HttpHeaders.SET_COOKIE).single { it.startsWith(SingleSignOn.SESSION_COOKIE) } shouldContain "SameSite=Lax"

            // Only the shared cookie, as another app's page would have it: a session of its own.
            own(refresh(cookie))
        }

        test("a session another app issued opens one here, for an account kept here only, and not while that app cannot say") {
            val name = account()
            val id = userStore.findByUsername(name)!!.id
            val session = UUID.randomUUID()
            members.mediaLog.sessions = { secret -> VerifiedSession(id, session).takeIf { secret == "secret" } }
            val fromThere = Cookie(SingleSignOn.SESSION_COOKIE, "MediaLog~secret")
            own(refresh(fromThere))
            refresh(Cookie(SingleSignOn.SESSION_COOKIE, "MediaLog~other"), expected = 401)
            refresh(Cookie(SingleSignOn.SESSION_COOKIE, "Nobody~secret"), expected = 401)
            refresh(Cookie(SingleSignOn.SESSION_COOKIE, "garbage"), expected = 401)

            members.mediaLog.sessions = { VerifiedSession(UUID.randomUUID(), session) }
            refresh(fromThere, expected = 401)

            members.mediaLog.reachable = false
            refresh(fromThere, expected = 401)
        }

        test("signing out ends the session in every app and clears the cookie") {
            val signedIn = login(account())
            val cookie = shared(signedIn).shouldNotBeNull()
            val signedOut = mockMvc.perform(post("/auth/logout").cookie(own(signedIn), cookie).with(csrf())).andReturn()
            shared(signedOut).shouldNotBeNull().maxAge shouldBe 0
            refresh(cookie, expected = 401)
            delivery.deliver()
            members.mediaLog.delivered.single { it.type == PeerEventType.SESSION_ENDED.name }.data.path("session").asString().shouldNotBeNull()
        }

        test("a session another app ended ends here as well") {
            val name = account()
            val signedIn = login(name)
            val refreshed = refresh(shared(signedIn).shouldNotBeNull())
            val session = dsl.select(SSO_SESSIONS.ID).from(SSO_SESSIONS).where(SSO_SESSIONS.USER_ID.eq(userStore.findByUsername(name)!!.id)).fetchSingle(SSO_SESSIONS.ID)
            if (seq == 0L) dsl.deleteFrom(PEER_INBOX).execute()
            val body = json.writeValueAsString(
                mapOf("epoch" to EPOCH, "events" to listOf(mapOf("seq" to ++seq, "type" to "SESSION_ENDED", "accountId" to UUID.randomUUID(), "data" to mapOf("session" to session)))),
            )
            mockMvc.perform(post("/peer/events").contentType(MediaType.APPLICATION_JSON).content(body).fromPeer("POST", "/peer/events", body))
                .andExpect(status().isOk)
            refresh(own(refreshed), expected = 401)
        }

        test("a member asks whether a token issued here opens a session") {
            val name = account()
            val token = shared(login(name)).shouldNotBeNull().value.substringAfter('~')
            val ask = { secret: String ->
                val body = json.writeValueAsString(mapOf("secret" to secret))
                mockMvc.perform(post("/peer/sessions/verify").contentType(MediaType.APPLICATION_JSON).content(body).fromPeer("POST", "/peer/sessions/verify", body))
            }
            ask(token).andExpect(status().isOk).andReturn().response.contentAsString shouldContain userStore.findByUsername(name)!!.id.toString()
            ask("unknown").andExpect(status().isNotFound)
        }
    }

    private companion object {
        val EPOCH: UUID = UUID.randomUUID()
    }
}
