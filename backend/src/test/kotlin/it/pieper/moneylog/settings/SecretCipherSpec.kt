package it.pieper.moneylog.settings

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotContain
import org.springframework.web.server.ResponseStatusException
import java.util.Base64

class SecretCipherSpec : FunSpec({
    fun key(fill: Int) = Base64.getEncoder().encodeToString(ByteArray(32) { fill.toByte() })

    test("a secret opens again with the same key and for the same field only") {
        val cipher = SecretCipher(key(1))
        val sealed = cipher.seal("mail password", "smtp-password")
        sealed shouldNotContain "smtp-password"
        // Sealed anew each time, so equal secrets do not show as equal.
        cipher.seal("mail password", "smtp-password") shouldNotBe sealed
        cipher.open("mail password", sealed) shouldBe "smtp-password"
        cipher.open("TMDB token", sealed) shouldBe ""
        SecretCipher(key(2)).open("mail password", sealed) shouldBe ""
        cipher.open("mail password", sealed.dropLast(4) + "AAAA") shouldBe ""
        // Nor what was never sealed.
        cipher.open("mail password", "smtp-password") shouldBe ""
        cipher.seal("mail password", "") shouldBe ""
        cipher.open("mail password", "") shouldBe ""
    }

    test("without a key nothing is kept, and a key of another length is refused on startup") {
        val keyless = SecretCipher("")
        shouldThrow<ResponseStatusException> { keyless.seal("mail password", "smtp-password") }
        keyless.seal("mail password", "") shouldBe ""
        keyless.open("mail password", SecretCipher(key(1)).seal("mail password", "smtp-password")) shouldBe ""
        shouldThrow<IllegalStateException> { SecretCipher("c2hvcnQ=") }
        shouldThrow<IllegalStateException> { SecretCipher("not base64!") }
    }
})
