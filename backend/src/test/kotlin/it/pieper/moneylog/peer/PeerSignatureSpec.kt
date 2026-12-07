package it.pieper.moneylog.peer

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotContain
import it.pieper.loglib.peer.PeerSecrets
import it.pieper.loglib.peer.PeerSignature
import java.time.Instant
import java.util.Base64

/** The same values as in the sister app's PeerSignatureSpec: both apps must sign alike. */
class PeerSignatureSpec : FunSpec({
    val key = Base64.getDecoder().decode("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=")
    val body = """{"events":[]}""".toByteArray()
    val timestamp = 1764201600L

    test("signs as the other app does") {
        PeerSignature.sign(key, "Sender", "POST", "/peer/events", timestamp, body) shouldBe "ZBXeO7sBlgj954JBPkoGe0ME9WYSB6Kgg//xuqmKyhM="
    }

    test("takes a signature only within five minutes, for the same request, sender and key") {
        val signature = PeerSignature.sign(key, "Sender", "POST", "/peer/events", timestamp, body)
        fun valid(at: Long, withBody: ByteArray = body, withKey: ByteArray = key, from: String = "Sender") =
            PeerSignature.valid(withKey, from, "POST", "/peer/events", timestamp, withBody, signature, Instant.ofEpochSecond(at))

        valid(timestamp + 299) shouldBe true
        valid(timestamp - 299) shouldBe true
        valid(timestamp + 301) shouldBe false
        valid(timestamp, withBody = """{"events":[1]}""".toByteArray()) shouldBe false
        valid(timestamp, withKey = "another key of thirty-two bytes!".toByteArray()) shouldBe false
        // Sent back to the app that sent it, it is not taken as the other's.
        valid(timestamp, from = "Receiver") shouldBe false
        PeerSignature.valid(key, "Sender", "POST", "/peer/events", timestamp, body, "not base64 at all", Instant.ofEpochSecond(timestamp)) shouldBe false
    }

    test("the query is part of what is signed") {
        PeerSignature.sign(key, "Sender", "GET", "/peer/usernames?all=1", timestamp, ByteArray(0)) shouldNotBe
            PeerSignature.sign(key, "Sender", "GET", "/peer/usernames", timestamp, ByteArray(0))
    }

    test("a password goes sealed: only the key opens it, and a changed one does not open") {
        val sealed = PeerSecrets.seal(key, "correct horse battery staple")
        sealed shouldNotContain "horse"
        PeerSecrets.open(key, sealed) shouldBe "correct horse battery staple"
        PeerSecrets.open("another key of thirty-two bytes!".toByteArray(), sealed) shouldBe null
        PeerSecrets.open(key, sealed.dropLast(2) + "AA") shouldBe null
        PeerSecrets.open(key, "correct horse battery staple") shouldBe null
        // Each time sealed anew.
        PeerSecrets.seal(key, "correct horse battery staple") shouldNotBe sealed
    }
})
