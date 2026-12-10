package it.pieper.moneylog.money

import it.pieper.moneylog.jooq.tables.references.CATEGORIES
import it.pieper.moneylog.jooq.tables.references.ENTRIES
import it.pieper.moneylog.jooq.tables.references.PAYEES
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.UUID

/** What went to or came from a category in a period; [categoryId] is null for entries without one. */
data class CategoryTotal(
    val categoryId: UUID?,
    val amount: BigDecimal,
    val entries: Int,
    /** The category's monthly budget for the period's days, if it has one. */
    val budget: BigDecimal? = null,
)

data class PayeeTotal(val payee: PayeeRef, val amount: BigDecimal, val entries: Int)

/** A month's spending and income, and what was put aside less what was taken back. */
data class MonthTotal(val month: YearMonth, val spent: BigDecimal, val income: BigDecimal, val saved: BigDecimal)

data class OverviewResponse(
    val from: LocalDate,
    val to: LocalDate,
    val currency: String,
    val spent: BigDecimal,
    val income: BigDecimal,
    /** The account's monthly budget for the period's days, if it has one. */
    val budget: BigDecimal?,
    /**
     * What the account had for the period, to weigh its spending against: its income where it logged
     * any, else its budget; null when it has neither.
     */
    val available: BigDecimal?,
    /** What was spent in the period of the same length just before. */
    val previousSpent: BigDecimal,
    /** What was put aside less what was taken back from savings: below zero when more was taken back. */
    val saved: BigDecimal,
    /** What was spent on the same days a year before; null when the account logged nothing that far back. */
    val yearAgoSpent: BigDecimal?,
    val expenses: List<CategoryTotal>,
    val incomes: List<CategoryTotal>,
    val topPayees: List<PayeeTotal>,
    val months: List<MonthTotal>,
)

/** The account's spending and income over a period: by category, by payee and by month. */
@Service
class OverviewService(
    private val dsl: DSLContext,
    private val categories: CategoryService,
    private val entries: EntryService,
) {

    @Transactional
    fun overview(userId: UUID, from: LocalDate, to: LocalDate): OverviewResponse {
        EntryService.validPeriod(from, to)
        val settings = categories.settings(userId)
        entries.catchUp(userId)
        val inPeriod = ENTRIES.USER_ID.eq(userId).and(ENTRIES.DAY.between(from, to))

        val budgets = dsl.select(CATEGORIES.ID, CATEGORIES.MONTHLY_BUDGET).from(CATEGORIES)
            .where(CATEGORIES.USER_ID.eq(userId).and(CATEGORIES.KIND.eq(MoneyKind.EXPENSE)).and(CATEGORIES.MONTHLY_BUDGET.isNotNull))
            .fetchMap(CATEGORIES.ID, CATEGORIES.MONTHLY_BUDGET)
        val byCategory = dsl.select(ENTRIES.KIND, ENTRIES.CATEGORY_ID, DSL.sum(ENTRIES.AMOUNT), DSL.count())
            .from(ENTRIES).where(inPeriod)
            .groupBy(ENTRIES.KIND, ENTRIES.CATEGORY_ID)
            .orderBy(DSL.sum(ENTRIES.AMOUNT).desc())
            .fetch {
                it.value1()!! to CategoryTotal(it.value2(), it.value3()!!, it.value4()!!, it.value2()?.let(budgets::get)?.let { budget -> prorate(budget, from, to) })
            }
        val expenses = byCategory.filter { it.first == MoneyKind.EXPENSE }.map { it.second }
        val incomes = byCategory.filter { it.first == MoneyKind.INCOME }.map { it.second }
        // Categories with a budget show even where nothing was spent yet.
        val unspent = budgets.keys.filterNotNull().filter { id -> expenses.none { it.categoryId == id } }
            .map { CategoryTotal(it, BigDecimal.ZERO.setScale(2), 0, prorate(budgets.getValue(it)!!, from, to)) }

        val spent = expenses.sumOf(CategoryTotal::amount)
        val income = incomes.sumOf(CategoryTotal::amount)
        val budget = settings.monthlyBudget?.let { prorate(it, from, to) }

        val length = ChronoUnit.DAYS.between(from, to) + 1
        val previousSpent = dsl.select(DSL.coalesce(DSL.sum(ENTRIES.AMOUNT), BigDecimal.ZERO)).from(ENTRIES)
            .where(ENTRIES.USER_ID.eq(userId).and(ENTRIES.KIND.eq(MoneyKind.EXPENSE)).and(ENTRIES.DAY.between(from.minusDays(length), from.minusDays(1))))
            .fetchSingle().value1()!!
        val firstDay = dsl.select(DSL.min(ENTRIES.DAY)).from(ENTRIES).where(ENTRIES.USER_ID.eq(userId)).fetchSingle().value1()
        val yearAgoSpent = firstDay?.takeIf { !it.isAfter(to.minusYears(1)) }?.let {
            dsl.select(DSL.coalesce(DSL.sum(ENTRIES.AMOUNT), BigDecimal.ZERO)).from(ENTRIES)
                .where(ENTRIES.USER_ID.eq(userId).and(ENTRIES.KIND.eq(MoneyKind.EXPENSE)).and(ENTRIES.DAY.between(from.minusYears(1), to.minusYears(1))))
                .fetchSingle().value1()!!.setScale(2)
        }

        val topPayees = dsl.select(PAYEES.ID, PAYEES.NAME, PAYEES.KIND, DSL.sum(ENTRIES.AMOUNT), DSL.count())
            .from(ENTRIES).join(PAYEES).on(PAYEES.ID.eq(ENTRIES.PAYEE_ID))
            .where(inPeriod.and(ENTRIES.KIND.eq(MoneyKind.EXPENSE)))
            .groupBy(PAYEES.ID, PAYEES.NAME, PAYEES.KIND)
            .orderBy(DSL.sum(ENTRIES.AMOUNT).desc(), PAYEES.NAME)
            .limit(TOP_PAYEES)
            .fetch { PayeeTotal(PayeeRef(it.value1()!!, it.value2()!!, it.value3()!!), it.value4()!!, it.value5()!!) }

        val month = DSL.field("to_char({0}, 'YYYY-MM')", String::class.java, ENTRIES.DAY)
        val byMonth = dsl.select(month, ENTRIES.KIND, DSL.sum(ENTRIES.AMOUNT)).from(ENTRIES).where(inPeriod)
            .groupBy(month, ENTRIES.KIND)
            .fetch { Triple(YearMonth.parse(it.value1()!!), it.value2()!!, it.value3()!!) }
        val months = generateSequence(YearMonth.from(from)) { it.plusMonths(1) }.takeWhile { !it.isAfter(YearMonth.from(to)) }
            .map { yearMonth ->
                fun total(kind: MoneyKind) = byMonth.filter { it.first == yearMonth && it.second == kind }.sumOf { it.third }.setScale(2)
                MonthTotal(yearMonth, total(MoneyKind.EXPENSE), total(MoneyKind.INCOME), total(MoneyKind.SAVING) - total(MoneyKind.WITHDRAWAL))
            }.toList()

        return OverviewResponse(
            from, to, settings.currency,
            spent.setScale(2), income.setScale(2), budget,
            if (income.signum() > 0) income.setScale(2) else budget,
            previousSpent.setScale(2),
            months.fold(BigDecimal.ZERO) { saved, month -> saved + month.saved }.setScale(2),
            yearAgoSpent,
            expenses + unspent, incomes, topPayees, months,
        )
    }

    companion object {
        const val TOP_PAYEES = 8

        /**
         * A monthly amount for the days from [from] to [to]: whole months count whole, a part of a
         * month by its share of that month's days.
         */
        fun prorate(monthly: BigDecimal, from: LocalDate, to: LocalDate): BigDecimal {
            var total = BigDecimal.ZERO
            var month = YearMonth.from(from)
            while (!month.isAfter(YearMonth.from(to))) {
                val start = maxOf(from, month.atDay(1))
                val end = minOf(to, month.atEndOfMonth())
                val days = ChronoUnit.DAYS.between(start, end) + 1
                total += monthly.multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(month.lengthOfMonth().toLong()), 10, RoundingMode.HALF_UP)
                month = month.plusMonths(1)
            }
            return total.setScale(2, RoundingMode.HALF_UP)
        }
    }
}
