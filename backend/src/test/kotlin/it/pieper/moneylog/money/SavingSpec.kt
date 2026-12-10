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
import java.math.BigDecimal
import java.time.YearMonth
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SavingSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var insights: InsightsService

    private val json = JsonMapper.builder().build()

    private fun account() = UUID.randomUUID().toString().take(8).let { userStore.create("s$it", "s$it@example.test", "correct horse battery staple").id }
    private fun MockHttpServletRequestBuilder.by(userId: UUID) = with(jwt().jwt { it.subject(userId.toString()) }).with(csrf())
    private fun MockHttpServletRequestBuilder.body(value: Any) = contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(value))
    private fun log(user: UUID, body: Map<String, Any?>) {
        mockMvc.perform(post("/api/money/entries").by(user).body(body)).andExpect(status().isCreated)
    }
    private fun read(user: UUID, path: String) =
        json.readTree(mockMvc.perform(get(path).by(user)).andExpect(status().isOk).andReturn().response.contentAsString)

    init {
        test("money put aside is neither spent nor received, and the overview tells it apart") {
            val user = account()
            log(user, mapOf("day" to "2026-11-02", "amount" to 3000, "kind" to "INCOME"))
            log(user, mapOf("day" to "2026-11-03", "amount" to 40))
            log(user, mapOf("day" to "2026-11-04", "amount" to 500, "kind" to "SAVING", "payeeName" to "Depot", "payeeKind" to "OTHER"))
            log(user, mapOf("day" to "2026-11-20", "amount" to 120, "kind" to "WITHDRAWAL", "payeeName" to "Depot"))

            val overview = read(user, "/api/money/overview?from=2026-11-01&to=2026-11-30")
            overview["spent"].decimalValue().compareTo(BigDecimal(40)) shouldBe 0
            overview["income"].decimalValue().compareTo(BigDecimal(3000)) shouldBe 0
            overview["saved"].decimalValue().compareTo(BigDecimal(380)) shouldBe 0
            overview["months"][0]["saved"].decimalValue().compareTo(BigDecimal(380)) shouldBe 0
            // What was put aside at a payee is not what was spent there.
            read(user, "/api/money/payees")[0]["spent"].decimalValue().compareTo(BigDecimal.ZERO) shouldBe 0
        }

        test("money put aside has no category, and no category is for it") {
            val user = account()
            val groceries = read(user, "/api/money/categories")[0]["id"].stringValue()
            mockMvc.perform(post("/api/money/entries").by(user).body(mapOf("day" to "2026-11-02", "amount" to 5, "kind" to "SAVING", "categoryId" to groceries)))
                .andExpect(status().isBadRequest)
            mockMvc.perform(post("/api/money/categories").by(user).body(mapOf("kind" to "SAVING", "name" to "ETF", "color" to "blue")))
                .andExpect(status().isBadRequest)
        }

        test("against income, a savings plan is not there to spend") {
            val user = account()
            val month = YearMonth.now().plusMonths(2)
            val today = month.atDay(10)
            log(user, mapOf("day" to month.atDay(1).toString(), "amount" to 3100, "kind" to "INCOME"))
            log(user, mapOf("day" to month.atDay(15).toString(), "amount" to 600, "kind" to "SAVING", "repeat" to "MONTHLY"))

            val forecast = insights.insights(user, today).forecast
            forecast.saving.compareTo(BigDecimal(600)) shouldBe 0
            forecast.fromIncome shouldBe true
            // 3100 less the 600 put aside, over the days from the 10th on.
            val days = BigDecimal.valueOf(month.lengthOfMonth() - 9L)
            forecast.safePerDay!!.compareTo(BigDecimal(2500).divide(days, 2, java.math.RoundingMode.DOWN)) shouldBe 0
        }
    }
}
