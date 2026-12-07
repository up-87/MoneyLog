package it.pieper.moneylog.peer

import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.MockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import java.net.URI
import java.time.Instant

@PeerTest
class PeerServerSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc

    init {
        test("the internal port answers only signed requests") {
            mockMvc.perform(get("/peer/ping").onPeerPort()).andExpect(status().isUnauthorized)
            mockMvc.perform(get("/peer/ping").fromPeer("GET", "/peer/ping")).andExpect(status().isNoContent)
            mockMvc.perform(get("/peer/ping").fromPeer("GET", "/peer/ping", at = Instant.now().minusSeconds(600)))
                .andExpect(status().isUnauthorized)
            // Signed for another path.
            mockMvc.perform(get("/peer/ping").fromPeer("GET", "/peer/usernames")).andExpect(status().isUnauthorized)
        }

        test("a request this app signed itself, sent back to it, is turned away") {
            mockMvc.perform(get("/peer/ping").fromPeer("GET", "/peer/ping", from = "MoneyLog")).andExpect(status().isUnauthorized)
        }

        test("only a member signs, and only for this app: one sent to another member is not taken here") {
            mockMvc.perform(get("/peer/ping").fromPeer("GET", "/peer/ping", from = "PlaceLog")).andExpect(status().isNoContent)
            mockMvc.perform(get("/peer/ping").fromPeer("GET", "/peer/ping", from = "Stranger")).andExpect(status().isUnauthorized)
            mockMvc.perform(get("/peer/ping").fromPeer("GET", "/peer/ping", from = "PlaceLog", to = "MediaLog")).andExpect(status().isUnauthorized)
        }

        test("the query is signed with the path") {
            mockMvc.perform(get("/peer/ping?x=1").fromPeer("GET", "/peer/ping")).andExpect(status().isUnauthorized)
            mockMvc.perform(get("/peer/ping?x=1").fromPeer("GET", "/peer/ping?x=1")).andExpect(status().isNoContent)
        }

        test("a body larger than a megabyte is not read") {
            val big = "x".repeat(1_048_577)
            mockMvc.perform(post("/peer/events").contentType(MediaType.APPLICATION_JSON).content(big).fromPeer("POST", "/peer/events", big))
                .andExpect(status().isPayloadTooLarge)
        }

        test("the main port never passes the peer's paths on") {
            mockMvc.perform(get("/peer/ping")).andExpect(status().isNotFound)
            mockMvc.perform(get("/peer/ping").fromPeer("GET", "/peer/ping").with { it.localPort = 8080; it.serverPort = 8080; it })
                .andExpect(status().isNotFound)
        }

        test("the main port turns the members' paths away however they are written") {
            mockMvc.perform(get(URI("/%70eer/ping"))).andExpect(status().isNotFound)
            mockMvc.perform(get(URI("/%70eer/usernames")).with(jwt())).andExpect(status().isNotFound)
            mockMvc.perform(get(URI("/peer/../peer/ping"))).andExpect(status().is4xxClientError)
        }

        test("the internal port serves nothing but the peer's paths") {
            mockMvc.perform(get("/public/setup").fromPeer("GET", "/public/setup")).andExpect(status().isNotFound)
        }
    }
}
