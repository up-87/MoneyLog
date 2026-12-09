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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BudgetAlertSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore

    private val json = JsonMapper.builder().build()
    private val today = LocalDate.now().toString()
    private val month = YearMonth.now().toString()

    private fun account() = UUID.randomUUID().toString().take(8).let { userStore.create("b$it", "b$it@example.test", "correct horse battery staple").id }
    private fun MockHttpServletRequestBuilder.by(userId: UUID) = with(jwt().jwt { it.subject(userId.toString()) }).with(csrf())
    private fun MockHttpServletRequestBuilder.body(value: Any) = contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(value))
    private fun read(user: UUID, path: String) =
        json.readTree(mockMvc.perform(get(path).by(user)).andExpect(status().isOk).andReturn().response.contentAsString)
    private fun log(user: UUID, body: Map<String, Any?>) {
        mockMvc.perform(post("/api/money/entries").by(user).body(body)).andExpect(status().isCreated)
    }
    private fun subjects(user: UUID) = read(user, "/api/notifications").let { list -> (0 until list.size()).map { list[it]["subject"].stringValue() } }

    init {
        test("the bell tells once a month when a category's budget is at 80 % and when it is used up") {
            val user = account()
            val dining = read(user, "/api/money/categories").first { it["preset"]?.stringValue() == "DINING" }["id"].stringValue()
            mockMvc.perform(put("/api/money/categories/$dining").by(user).body(mapOf("color" to "orange", "monthlyBudget" to 100))).andExpect(status().isOk)

            log(user, mapOf("day" to today, "amount" to 50, "categoryId" to dining))
            subjects(user) shouldBe emptyList<String>()
            log(user, mapOf("day" to today, "amount" to 30, "categoryId" to dining))
            subjects(user) shouldBe listOf("$month|80|$dining")
            read(user, "/api/notifications")[0]["type"].stringValue() shouldBe "BUDGET_REACHED"

            // Thrown away, it does not come again; going over tells the next share.
            mockMvc.perform(delete("/api/notifications").by(user)).andExpect(status().isNoContent)
            log(user, mapOf("day" to today, "amount" to 5, "categoryId" to dining))
            subjects(user) shouldBe emptyList<String>()
            log(user, mapOf("day" to today, "amount" to 20, "categoryId" to dining))
            subjects(user) shouldBe listOf("$month|100|$dining")
        }

        test("a jump past both tells only that the account's budget is used up, and only when it wants to be told") {
            val user = account()
            mockMvc.perform(put("/api/money/settings").by(user).body(mapOf("currency" to "EUR", "monthlyBudget" to 1000))).andExpect(status().isOk)
            log(user, mapOf("day" to today, "amount" to 1200))
            subjects(user) shouldBe listOf("$month|100|")

            val quiet = account()
            mockMvc.perform(put("/api/money/settings").by(quiet).body(mapOf("currency" to "EUR", "monthlyBudget" to 1000, "budgetAlerts" to false)))
                .andExpect(status().isOk)
            read(quiet, "/api/money/settings")["budgetAlerts"].booleanValue() shouldBe false
            log(quiet, mapOf("day" to today, "amount" to 1200))
            subjects(quiet) shouldBe emptyList<String>()
        }

        test("spending logged for another month tells nothing") {
            val user = account()
            mockMvc.perform(put("/api/money/settings").by(user).body(mapOf("currency" to "EUR", "monthlyBudget" to 100))).andExpect(status().isOk)
            log(user, mapOf("day" to LocalDate.now().minusMonths(1).withDayOfMonth(1).toString(), "amount" to 500))
            subjects(user) shouldBe emptyList<String>()
        }
    }
}
