package it.pieper.moneylog.money

import it.pieper.moneylog.jooq.tables.references.CATEGORIES
import it.pieper.moneylog.jooq.tables.references.ENTRIES
import it.pieper.moneylog.jooq.tables.references.MONEY_SETTINGS
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Currency
import java.util.UUID

data class MoneySettings(
    /** The currency of all of the account's amounts (ISO 4217). */
    val currency: String = "EUR",
    /** What the account has for a month, to weigh its spending against where it logs no income. */
    val monthlyBudget: BigDecimal? = null,
    /** How the account usually pays, what a new entry starts with. */
    val defaultPayment: Payment? = null,
    /** Whether the bell tells when the month's spending reaches 80 % and 100 % of a budget. */
    val budgetAlerts: Boolean = true,
)

data class CategoryRequest(
    val kind: MoneyKind = MoneyKind.EXPENSE,
    val name: String = "",
    val color: String = "gray",
    val monthlyBudget: BigDecimal? = null,
)

data class CategoryResponse(
    val id: UUID,
    val kind: MoneyKind,
    /** One of [PRESET_CATEGORIES], named in the reader's language while [name] is empty. */
    val preset: String?,
    val name: String?,
    val color: String,
    val monthlyBudget: BigDecimal?,
    /** How many entries it holds. */
    val entries: Int,
)

data class CategoryOrderRequest(val ids: List<UUID> = emptyList())

/**
 * The account's money settings and its categories. An account is set up the first time it asks for
 * either: its settings row is written and it gets the preset categories, once, so categories it
 * deletes later stay deleted.
 */
@Service
class CategoryService(private val dsl: DSLContext) {

    /** Writes the settings and the preset categories unless the account has them already. */
    @Transactional
    fun ensureSetUp(userId: UUID) {
        val created = dsl.insertInto(MONEY_SETTINGS)
            .set(MONEY_SETTINGS.USER_ID, userId)
            .set(MONEY_SETTINGS.CURRENCY, "EUR")
            .set(MONEY_SETTINGS.UPDATED_AT, now())
            .onConflictDoNothing()
            .execute()
        if (created == 0) return
        val now = now()
        PRESET_CATEGORIES.forEachIndexed { position, (kind, preset, color) ->
            dsl.insertInto(CATEGORIES)
                .set(CATEGORIES.ID, UUID.randomUUID())
                .set(CATEGORIES.USER_ID, userId)
                .set(CATEGORIES.KIND, kind)
                .set(CATEGORIES.PRESET, preset)
                .set(CATEGORIES.COLOR, color)
                .set(CATEGORIES.POSITION, position)
                .set(CATEGORIES.CREATED_AT, now)
                .set(CATEGORIES.UPDATED_AT, now)
                .execute()
        }
    }

    @Transactional
    fun settings(userId: UUID): MoneySettings {
        ensureSetUp(userId)
        return dsl.select(MONEY_SETTINGS.CURRENCY, MONEY_SETTINGS.MONTHLY_BUDGET, MONEY_SETTINGS.DEFAULT_PAYMENT, MONEY_SETTINGS.BUDGET_ALERTS).from(MONEY_SETTINGS)
            .where(MONEY_SETTINGS.USER_ID.eq(userId))
            .fetchSingle { MoneySettings(it.value1()!!, it.value2(), it.value3(), it.value4()!!) }
    }

    /** Changing the currency names the amounts anew; it does not convert them. */
    @Transactional
    fun saveSettings(userId: UUID, request: MoneySettings): MoneySettings {
        ensureSetUp(userId)
        val currency = request.currency.trim().uppercase()
        require(runCatching { Currency.getInstance(currency) }.isSuccess) { "Choose a currency by its three-letter code." }
        val budget = request.monthlyBudget?.let(::validAmount)
        dsl.update(MONEY_SETTINGS)
            .set(MONEY_SETTINGS.CURRENCY, currency)
            .set(MONEY_SETTINGS.MONTHLY_BUDGET, budget)
            .set(MONEY_SETTINGS.DEFAULT_PAYMENT, request.defaultPayment)
            .set(MONEY_SETTINGS.BUDGET_ALERTS, request.budgetAlerts)
            .set(MONEY_SETTINGS.UPDATED_AT, now())
            .where(MONEY_SETTINGS.USER_ID.eq(userId))
            .execute()
        return MoneySettings(currency, budget, request.defaultPayment, request.budgetAlerts)
    }

    @Transactional
    fun categories(userId: UUID): List<CategoryResponse> {
        ensureSetUp(userId)
        return responses(CATEGORIES.USER_ID.eq(userId))
    }

    @Transactional
    fun create(userId: UUID, request: CategoryRequest): CategoryResponse {
        ensureSetUp(userId)
        require(request.kind.categorized) { "Only spending and income have categories." }
        val name = validName(userId, request.kind, request.name, null)
        val position = dsl.select(DSL.coalesce(DSL.max(CATEGORIES.POSITION), -1)).from(CATEGORIES)
            .where(CATEGORIES.USER_ID.eq(userId)).fetchSingle().value1()!! + 1
        val id = UUID.randomUUID()
        val now = now()
        dsl.insertInto(CATEGORIES)
            .set(CATEGORIES.ID, id)
            .set(CATEGORIES.USER_ID, userId)
            .set(CATEGORIES.KIND, request.kind)
            .set(CATEGORIES.NAME, name)
            .set(CATEGORIES.COLOR, validColor(request.color))
            .set(CATEGORIES.MONTHLY_BUDGET, request.monthlyBudget?.let(::validAmount))
            .set(CATEGORIES.POSITION, position)
            .set(CATEGORIES.CREATED_AT, now)
            .set(CATEGORIES.UPDATED_AT, now)
            .execute()
        return responses(CATEGORIES.ID.eq(id)).single()
    }

    /**
     * Renames a category, recolours it and sets its budget; its kind stays. A preset category keeps
     * the name given to it; with none it is named in the reader's language again.
     */
    @Transactional
    fun update(userId: UUID, id: UUID, request: CategoryRequest): CategoryResponse {
        val current = dsl.select(CATEGORIES.KIND, CATEGORIES.PRESET).from(CATEGORIES).where(own(id, userId)).fetchOne()
            ?: throw notFound()
        val name = if (current.value2() != null && request.name.isBlank()) null else validName(userId, current.value1()!!, request.name, id)
        dsl.update(CATEGORIES)
            .set(CATEGORIES.NAME, name)
            .set(CATEGORIES.COLOR, validColor(request.color))
            .set(CATEGORIES.MONTHLY_BUDGET, request.monthlyBudget?.let(::validAmount))
            .set(CATEGORIES.UPDATED_AT, now())
            .where(own(id, userId))
            .execute()
        return responses(CATEGORIES.ID.eq(id)).single()
    }

    /** Its entries and payees stay, without a category. */
    @Transactional
    fun delete(userId: UUID, id: UUID) {
        if (dsl.deleteFrom(CATEGORIES).where(own(id, userId)).execute() != 1) throw notFound()
    }

    /** Puts the account's categories in the order given; those not named keep their place after them. */
    @Transactional
    fun reorder(userId: UUID, request: CategoryOrderRequest) {
        require(request.ids.distinct().size == request.ids.size) { "A category can be listed only once." }
        val all = dsl.select(CATEGORIES.ID).from(CATEGORIES).where(CATEGORIES.USER_ID.eq(userId))
            .orderBy(CATEGORIES.POSITION, CATEGORIES.CREATED_AT).fetch(CATEGORIES.ID).filterNotNull()
        if (!all.containsAll(request.ids)) throw notFound()
        (request.ids + (all - request.ids.toSet())).forEachIndexed { position, id ->
            dsl.update(CATEGORIES).set(CATEGORIES.POSITION, position).where(CATEGORIES.ID.eq(id)).execute()
        }
    }

    /** The kind of the category; fails unless it is the account's own. */
    fun kindOf(userId: UUID, id: UUID): MoneyKind =
        dsl.select(CATEGORIES.KIND).from(CATEGORIES).where(own(id, userId)).fetchOne()?.value1() ?: throw notFound()

    /** Fails unless the category is the account's own and of [kind]. */
    fun ownOfKind(userId: UUID, id: UUID, kind: MoneyKind) {
        require(kindOf(userId, id) == kind) { "This category is for the other kind of entry." }
    }

    private fun responses(condition: Condition): List<CategoryResponse> {
        val entries = DSL.field(DSL.selectCount().from(ENTRIES).where(ENTRIES.CATEGORY_ID.eq(CATEGORIES.ID)))
        return dsl.select(CATEGORIES.ID, CATEGORIES.KIND, CATEGORIES.PRESET, CATEGORIES.NAME, CATEGORIES.COLOR, CATEGORIES.MONTHLY_BUDGET, entries)
            .from(CATEGORIES)
            .where(condition)
            .orderBy(CATEGORIES.KIND, CATEGORIES.POSITION, CATEGORIES.CREATED_AT)
            .fetch { CategoryResponse(it.value1()!!, it.value2()!!, it.value3(), it.value4(), it.value5()!!, it.value6(), it.value7() ?: 0) }
    }

    private fun validName(userId: UUID, kind: MoneyKind, name: String, id: UUID?): String {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty() && trimmed.length <= 100) { "A category needs a name of at most 100 characters." }
        val sameName = CATEGORIES.USER_ID.eq(userId).and(CATEGORIES.KIND.eq(kind))
            .and(DSL.lower(CATEGORIES.NAME).eq(trimmed.lowercase()))
            .and(id?.let(CATEGORIES.ID::ne) ?: DSL.noCondition())
        if (dsl.fetchExists(CATEGORIES, sameName)) throw ResponseStatusException(HttpStatus.CONFLICT, "A category of this name exists already.")
        return trimmed
    }

    private fun validColor(color: String): String {
        require(color in CATEGORY_COLORS) { "Choose one of the category colours." }
        return color
    }

    private fun own(id: UUID, userId: UUID): Condition = CATEGORIES.ID.eq(id).and(CATEGORIES.USER_ID.eq(userId))

    private fun notFound() = ResponseStatusException(HttpStatus.NOT_FOUND, "Category was not found.")

    private fun now() = OffsetDateTime.now(ZoneOffset.UTC)
}
