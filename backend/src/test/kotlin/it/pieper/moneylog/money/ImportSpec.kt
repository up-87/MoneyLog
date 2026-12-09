package it.pieper.moneylog.money

import io.kotest.core.extensions.Extension
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import it.pieper.moneylog.auth.application.UserStore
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
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ImportSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore

    private val json = JsonMapper.builder().build()

    private fun account() = UUID.randomUUID().toString().take(8).let { userStore.create("i$it", "i$it@example.test", "correct horse battery staple").id }
    private fun MockHttpServletRequestBuilder.by(userId: UUID) = with(jwt().jwt { it.subject(userId.toString()) }).with(csrf())
    private fun MockHttpServletRequestBuilder.body(value: Any) = contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(value))
    private fun post(user: UUID, path: String, body: Any) =
        json.readTree(mockMvc.perform(post(path).by(user).body(body)).andExpect(status().isOk).andReturn().response.contentAsString)
    private fun read(user: UUID, path: String) =
        json.readTree(mockMvc.perform(get(path).by(user)).andExpect(status().isOk).andReturn().response.contentAsString)

    private fun row(ref: String, day: String, amount: Number, payee: String, kind: String = "EXPENSE") =
        mapOf("ref" to ref, "entry" to mapOf("kind" to kind, "day" to day, "amount" to amount, "payeeName" to payee, "payeeKind" to "OTHER", "payment" to "CARD"))

    init {
        test("rows of a statement become entries once, however often the statement is imported") {
            val user = account()
            val a = "a".repeat(64)
            val b = "b".repeat(64)
            val c = "c".repeat(64)
            val first = post(user, "/api/money/entries/import", mapOf("rows" to listOf(row(a, "2026-11-02", 12.5, "REWE"), row(b, "2026-11-03", 3000, "Employer", "INCOME"))))
            first["imported"].intValue() shouldBe 2
            first["known"].intValue() shouldBe 0

            post(user, "/api/money/entries/import/known", mapOf("refs" to listOf(a, c)))["refs"].let { (0 until it.size()).map { i -> it[i].stringValue() } } shouldBe listOf(a)
            // Another account knows none of them.
            post(account(), "/api/money/entries/import/known", mapOf("refs" to listOf(a)))["refs"].size() shouldBe 0

            val again = post(user, "/api/money/entries/import", mapOf("rows" to listOf(row(a, "2026-11-02", 12.5, "REWE"), row(c, "2026-11-04", 4.2, "rewe"))))
            again["imported"].intValue() shouldBe 1
            again["known"].intValue() shouldBe 1

            val entries = read(user, "/api/money/entries")
            entries.size() shouldBe 3
            // The payee is found by its name, whatever its case.
            read(user, "/api/money/payees").size() shouldBe 2
        }

        test("a row without its fingerprint, or a bad one, imports nothing") {
            val user = account()
            mockMvc.perform(post("/api/money/entries/import").by(user).body(mapOf("rows" to listOf(row("d".repeat(64), "2026-11-02", 1, "X"), row("nope", "2026-11-02", 1, "X")))))
                .andExpect(status().isBadRequest)
            mockMvc.perform(post("/api/money/entries/import").by(user).body(mapOf("rows" to listOf(row("e".repeat(64), "2026-11-02", 0, "X")))))
                .andExpect(status().isBadRequest)
            read(user, "/api/money/entries").size() shouldBe 0
        }
    }
}
