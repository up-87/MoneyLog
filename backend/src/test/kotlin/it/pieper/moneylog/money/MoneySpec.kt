package it.pieper.moneylog.money

import io.kotest.core.extensions.Extension
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.jooq.tables.references.ENTRIES
import org.jooq.DSLContext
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
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MoneySpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var entries: EntryService
    @Autowired private lateinit var dsl: DSLContext

    private val json = JsonMapper.builder().build()

    private fun account() = UUID.randomUUID().toString().take(8).let { userStore.create("m$it", "m$it@example.test", "correct horse battery staple").id }
    private fun MockHttpServletRequestBuilder.by(userId: UUID) = with(jwt().jwt { it.subject(userId.toString()) }).with(csrf())
    private fun MockHttpServletRequestBuilder.body(value: Any) = contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(value))

    private fun read(user: UUID, path: String) =
        json.readTree(mockMvc.perform(get(path).by(user)).andExpect(status().isOk).andReturn().response.contentAsString)

    private fun categoryId(user: UUID, preset: String): String =
        read(user, "/api/money/categories").first { it["preset"]?.stringValue() == preset }["id"].stringValue()

    private fun log(user: UUID, body: Map<String, Any?>) =
        json.readTree(mockMvc.perform(post("/api/money/entries").by(user).body(body)).andExpect(status().isCreated).andReturn().response.contentAsString)

    init {
        test("an account starts with the preset categories and its settings") {
            val user = account()
            val categories = read(user, "/api/money/categories")
            categories.size() shouldBe PRESET_CATEGORIES.size
            categories[0]["preset"].stringValue() shouldBe "GROCERIES"
            categories[0]["color"].stringValue() shouldBe "blue"
            read(user, "/api/money/settings")["currency"].stringValue() shouldBe "EUR"
            // Deleted, a preset stays deleted.
            mockMvc.perform(delete("/api/money/categories/${categoryId(user, "TRAVEL")}").by(user)).andExpect(status().isNoContent)
            read(user, "/api/money/categories").size() shouldBe PRESET_CATEGORIES.size - 1
        }

        test("an entry adds its payee, which then lends its category to the next") {
            val user = account()
            val groceries = categoryId(user, "GROCERIES")
            val first = log(user, mapOf("day" to "2026-11-02", "amount" to 23.45, "payeeName" to "Corner Market", "categoryId" to groceries, "payment" to "CARD"))
            first["payee"]["name"].stringValue() shouldBe "Corner Market"
            first["amount"].decimalValue() shouldBe BigDecimal("23.45")

            val second = log(user, mapOf("day" to "2026-11-03", "amount" to 5, "payeeName" to "corner market"))
            second["payee"]["id"].stringValue() shouldBe first["payee"]["id"].stringValue()
            second["categoryId"].stringValue() shouldBe groceries

            val payees = read(user, "/api/money/payees")
            payees.size() shouldBe 1
            payees[0]["entries"].intValue() shouldBe 2
            payees[0]["spent"].decimalValue().compareTo(BigDecimal("28.45")) shouldBe 0
        }

        test("amounts are above zero with at most two decimals, and categories match the entry's kind") {
            val user = account()
            mockMvc.perform(post("/api/money/entries").by(user).body(mapOf("day" to "2026-11-02", "amount" to 0))).andExpect(status().isBadRequest)
            mockMvc.perform(post("/api/money/entries").by(user).body(mapOf("day" to "2026-11-02", "amount" to 1.234))).andExpect(status().isBadRequest)
            mockMvc.perform(post("/api/money/entries").by(user).body(mapOf("day" to "2026-11-02", "amount" to 10, "kind" to "INCOME", "categoryId" to categoryId(user, "GROCERIES"))))
                .andExpect(status().isBadRequest)
        }

        test("the timeline shows a period's entries, newest first, and filters them") {
            val user = account()
            val dining = categoryId(user, "DINING")
            log(user, mapOf("day" to "2026-10-31", "amount" to 9, "note" to "before"))
            log(user, mapOf("day" to "2026-11-01", "amount" to 12, "payeeName" to "Pizzeria", "payeeKind" to "RESTAURANT", "categoryId" to dining))
            log(user, mapOf("day" to "2026-11-05", "amount" to 3000, "kind" to "INCOME", "categoryId" to categoryId(user, "SALARY")))

            val timeline = read(user, "/api/money/timeline?from=2026-11-01&to=2026-11-30")
            timeline["entries"].size() shouldBe 2
            timeline["entries"][0]["day"].stringValue() shouldBe "2026-11-05"
            read(user, "/api/money/timeline?from=2026-11-01&to=2026-11-30&kind=EXPENSE")["entries"].size() shouldBe 1
            read(user, "/api/money/timeline?from=2026-11-01&to=2026-11-30&category=$dining")["entries"].size() shouldBe 1
            read(user, "/api/money/timeline?from=2026-10-01&to=2026-11-30&q=pizz")["entries"].size() shouldBe 1
            read(user, "/api/money/timeline?from=2026-10-01&to=2026-11-30&category=none")["entries"].size() shouldBe 1
            read(user, "/api/money/timeline/days")["days"].size() shouldBe 3
            // Every entry, beyond any period, for downloading them all.
            read(user, "/api/money/entries").size() shouldBe 3
            read(account(), "/api/money/entries").size() shouldBe 0
        }

        test("the overview sums the spending by category and weighs it against income, else the budget") {
            val user = account()
            val dining = categoryId(user, "DINING")
            mockMvc.perform(put("/api/money/categories/$dining").by(user).body(mapOf("name" to "", "color" to "orange", "monthlyBudget" to 300)))
                .andExpect(status().isOk).andExpect(jsonPath("$.name").doesNotExist())
            mockMvc.perform(put("/api/money/settings").by(user).body(mapOf("currency" to "chf", "monthlyBudget" to 2000, "defaultPayment" to "CARD")))
                .andExpect(status().isOk).andExpect(jsonPath("$.defaultPayment").value("CARD"))
            read(user, "/api/money/settings")["defaultPayment"].stringValue() shouldBe "CARD"
            log(user, mapOf("day" to "2026-11-01", "amount" to 40, "categoryId" to dining))
            log(user, mapOf("day" to "2026-11-10", "amount" to 60, "categoryId" to dining))
            log(user, mapOf("day" to "2026-11-11", "amount" to 25))
            log(user, mapOf("day" to "2026-10-15", "amount" to 70))

            val overview = read(user, "/api/money/overview?from=2026-11-01&to=2026-11-30")
            overview["currency"].stringValue() shouldBe "CHF"
            overview["spent"].decimalValue().compareTo(BigDecimal(125)) shouldBe 0
            overview["available"].decimalValue().compareTo(BigDecimal(2000)) shouldBe 0
            overview["previousSpent"].decimalValue().compareTo(BigDecimal(70)) shouldBe 0
            overview["expenses"][0]["categoryId"].stringValue() shouldBe dining
            overview["expenses"][0]["budget"].decimalValue().compareTo(BigDecimal(300)) shouldBe 0
            overview["expenses"][1]["categoryId"].isNull shouldBe true
            // Nothing logged a year before: no comparison, rather than a zero.
            overview["yearAgoSpent"].isNull shouldBe true
            log(user, mapOf("day" to "2025-11-20", "amount" to 80))
            read(user, "/api/money/overview?from=2026-11-01&to=2026-11-30")["yearAgoSpent"].decimalValue().compareTo(BigDecimal(80)) shouldBe 0

            log(user, mapOf("day" to "2026-11-25", "amount" to 3100, "kind" to "INCOME"))
            read(user, "/api/money/overview?from=2026-11-01&to=2026-11-30")["available"].decimalValue().compareTo(BigDecimal(3100)) shouldBe 0
        }

        test("a monthly budget counts part months by their share of days") {
            OverviewService.prorate(BigDecimal(310), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 10)) shouldBe BigDecimal("100.00")
            OverviewService.prorate(BigDecimal(100), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)) shouldBe BigDecimal("1200.00")
        }

        test("a recurring entry writes its entries as their days come, the 31st on the last of shorter months") {
            val user = account()
            val rent = log(user, mapOf("day" to "2026-01-31", "amount" to 800, "payeeName" to "Landlord", "repeat" to "MONTHLY", "repeatUntil" to "2026-05-31"))
            // Begun in the past, it is caught up at once, up to its end.
            val days = dsl.select(ENTRIES.DAY).from(ENTRIES).where(ENTRIES.USER_ID.eq(user)).orderBy(ENTRIES.DAY).fetch(ENTRIES.DAY)
            days shouldBe listOf(31, 28, 31, 30, 31).mapIndexed { month, day -> LocalDate.of(2026, month + 1, day) }
            // Asked again, nothing is written twice; past its end, nothing more.
            entries.catchUp(user)
            entries.catchUp(user, LocalDate.of(2027, 1, 1))
            dsl.fetchCount(ENTRIES, ENTRIES.USER_ID.eq(user)) shouldBe 5

            val recurrence = read(user, "/api/money/recurrences")[0]
            recurrence["id"].stringValue() shouldBe rent["recurrenceId"].stringValue()
            recurrence["nextDay"].isNull shouldBe true
            mockMvc.perform(delete("/api/money/recurrences/${recurrence["id"].stringValue()}").by(user)).andExpect(status().isNoContent)
            dsl.fetchCount(ENTRIES, ENTRIES.USER_ID.eq(user)) shouldBe 5
        }

        test("an account sees and changes only its own money") {
            val user = account()
            val other = account()
            val entry = log(user, mapOf("day" to "2026-11-02", "amount" to 10))
            mockMvc.perform(get("/api/money/entries/${entry["id"].stringValue()}").by(other)).andExpect(status().isNotFound)
            mockMvc.perform(delete("/api/money/entries/${entry["id"].stringValue()}").by(other)).andExpect(status().isNotFound)
            read(other, "/api/money/timeline?from=2026-11-01&to=2026-11-30")["entries"].size() shouldBe 0
        }
    }
}
