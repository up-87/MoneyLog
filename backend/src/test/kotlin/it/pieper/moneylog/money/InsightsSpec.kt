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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InsightsSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var insights: InsightsService

    private val json = JsonMapper.builder().build()

    private fun account() = UUID.randomUUID().toString().take(8).let { userStore.create("i$it", "i$it@example.test", "correct horse battery staple").id }
    private fun MockHttpServletRequestBuilder.by(userId: UUID) = with(jwt().jwt { it.subject(userId.toString()) }).with(csrf())
    private fun MockHttpServletRequestBuilder.body(value: Any) = contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(value))

    private fun log(user: UUID, body: Map<String, Any?>) {
        mockMvc.perform(post("/api/money/entries").by(user).body(body)).andExpect(status().isCreated)
    }

    init {
        test("the forecast adds what is logged ahead, what recurrences will write and the usual day's spending") {
            val user = account()
            mockMvc.perform(put("/api/money/settings").by(user).body(mapOf("currency" to "EUR", "monthlyBudget" to 2000))).andExpect(status().isOk)
            // A month still to come, so the clock's own day writes none of its recurring entries.
            val month = YearMonth.now().plusMonths(2)
            val today = month.atDay(10)
            log(user, mapOf("day" to month.atDay(2).toString(), "amount" to 100))
            log(user, mapOf("day" to today.toString(), "amount" to 50))
            // Written at once for its first day, after today: to come.
            log(user, mapOf("day" to month.atDay(20).toString(), "amount" to 800, "repeat" to "MONTHLY"))
            // The 12th is written at once; the 19th and the 26th are still to be written.
            log(user, mapOf("day" to month.atDay(12).toString(), "amount" to 10, "repeat" to "WEEKLY"))

            val result = insights.insights(user, today)
            val forecast = result.forecast
            forecast.spent shouldBe BigDecimal("150.00")
            forecast.upcoming shouldBe BigDecimal("830.00")
            // 150 over the nine days since the first entry.
            forecast.dailyPace shouldBe BigDecimal("16.67")
            val after = month.lengthOfMonth() - 10L
            forecast.projected shouldBe BigDecimal("980.00") + BigDecimal("16.67") * BigDecimal.valueOf(after)
            forecast.available shouldBe BigDecimal("2000.00")
            forecast.safePerDay shouldBe BigDecimal("1020").divide(BigDecimal.valueOf(after + 1), 2, RoundingMode.DOWN)
            result.firstDay shouldBe month.atDay(2)
            result.days.map { it.day } shouldBe listOf(month.atDay(2), today)
            result.trends.single().recent shouldBe BigDecimal("150.00")
            result.trends.single().usual shouldBe BigDecimal("0.00")
        }

        test("income to come counts as what the month has, and the trends weigh 30 days against the usual") {
            val user = account()
            val month = YearMonth.now().plusMonths(2)
            val today = month.atDay(15)
            log(user, mapOf("day" to month.atDay(25).toString(), "amount" to 3000, "kind" to "INCOME", "repeat" to "MONTHLY"))
            // 90 to 31 days before: 300 in all, so 100 for 30 days usually; the last 30 days: 250.
            log(user, mapOf("day" to today.minusDays(80).toString(), "amount" to 300))
            log(user, mapOf("day" to today.minusDays(3).toString(), "amount" to 250))

            val result = insights.insights(user, today)
            result.forecast.available shouldBe BigDecimal("3000.00")
            result.trends.single().recent shouldBe BigDecimal("250.00")
            result.trends.single().usual shouldBe BigDecimal("100.00")
        }

        test("an account asks for its own insights") {
            val user = account()
            log(user, mapOf("day" to LocalDate.now().toString(), "amount" to 12.5))
            mockMvc.perform(get("/api/money/insights").by(user))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.forecast.spent").value(12.5))
                .andExpect(jsonPath("$.days.length()").value(1))
        }
    }
}
