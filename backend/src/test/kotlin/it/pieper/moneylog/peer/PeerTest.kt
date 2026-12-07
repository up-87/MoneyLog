package it.pieper.moneylog.peer

import it.pieper.loglib.federation.Federation
import it.pieper.loglib.peer.PeerSignature
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import java.time.Instant
import java.util.Base64

/** An installation in a federation with MediaLog and PlaceLog, all in one Spring context. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(
    properties = [
        "moneylog.federation.key=$PEER_TEST_KEY",
        "moneylog.federation.port=$PEER_TEST_PORT",
        "moneylog.federation.members[0].name=MediaLog",
        "moneylog.federation.members[0].url=http://localhost:1",
        "moneylog.federation.members[0].public-url=https://medialog.example.test",
        "moneylog.federation.members[1].name=PlaceLog",
        "moneylog.federation.members[1].url=http://localhost:2",
        "moneylog.federation.members[1].public-url=https://placelog.example.test",
    ],
)
@Import(FakeMembersConfiguration::class)
annotation class PeerTest

const val PEER_TEST_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="
const val PEER_TEST_PORT = 19082
fun testKey(): ByteArray = Base64.getDecoder().decode(PEER_TEST_KEY)

/** The member the tests' requests come from by default. */
const val PEER_TEST_SENDER = "MediaLog"

/**
 * The request as a member sends it: to the internal port, naming itself, signed for this app; [to]
 * signs it for another receiver instead.
 */
fun MockHttpServletRequestBuilder.fromPeer(
    method: String,
    path: String,
    body: String = "",
    at: Instant = Instant.now(),
    from: String = PEER_TEST_SENDER,
    to: String = FederationProperties.OWN_NAME,
) = with { request: MockHttpServletRequest ->
    request.localPort = PEER_TEST_PORT
    request.serverPort = PEER_TEST_PORT
    val timestamp = at.epochSecond
    request.addHeader(Federation.SENDER_HEADER, from)
    request.addHeader(PeerSignature.TIMESTAMP_HEADER, timestamp.toString())
    request.addHeader(
        PeerSignature.SIGNATURE_HEADER,
        PeerSignature.sign(testKey(), Federation.signer(from, to), method, path, timestamp, body.toByteArray()),
    )
    request
}

/** The internal port without a signature. */
fun MockHttpServletRequestBuilder.onPeerPort() =
    with { request: MockHttpServletRequest ->
        request.localPort = PEER_TEST_PORT
        request.serverPort = PEER_TEST_PORT
        request
    }
