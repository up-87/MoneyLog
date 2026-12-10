package it.pieper.moneylog.money

import it.pieper.moneylog.jooq.tables.references.ENTRIES
import it.pieper.moneylog.jooq.tables.references.RECURRENCES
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

/** What was spent on a day. */
data class DayTotal(val day: LocalDate, val spent: BigDecimal)

/** A category's spending of the last 30 days against what it usually takes in 30 days. */
data class CategoryTrend(val categoryId: UUID?, val recent: BigDecimal, val usual: BigDecimal)

/**
 * Where the month is heading: what was spent so far, what recurring entries still take, and what the
 * account usually spends a day besides them, so what it will likely have spent at the month's end.
 */
data class Forecast(
    val from: LocalDate,
    val to: LocalDate,
    val spent: BigDecimal,
    /** What entries logged ahead and recurring entries still take this month, after today. */
    val upcoming: BigDecimal,
    /** What recurring entries will still bring this month, after today, besides the income logged. */
    val upcomingIncome: BigDecimal,
    /** What the account usually spends a day besides its recurring entries. */
    val dailyPace: BigDecimal,
    /** What will likely have been spent by the month's end. */
    val projected: BigDecimal,
    /** What the month puts aside, logged and to come by recurring entries, less what it takes back. */
    val saving: BigDecimal,
    /** What the account has for the month: its income, logged and to come, else its budget; null without either. */
    val available: BigDecimal?,
    /** Whether [available] is the month's income, from which what it puts aside is kept out; else it is the budget. */
    val fromIncome: Boolean,
    /**
     * What it may still spend a day, today included, to end the month with nothing over; below zero
     * when it already is. Against income, what the month puts aside is not there to spend.
     */
    val safePerDay: BigDecimal?,
)

data class InsightsResponse(
    val today: LocalDate,
    val currency: String,
    /** The day of the account's first entry, so a streak never counts the days before it. */
    val firstDay: LocalDate?,
    val forecast: Forecast,
    /** What was spent on each day of the last year with any spending. */
    val days: List<DayTotal>,
    val trends: List<CategoryTrend>,
)

/** Looks ahead and around: the month's forecast, the year day by day, and which categories change. */
@Service
class InsightsService(
    private val dsl: DSLContext,
    private val categories: CategoryService,
    private val entries: EntryService,
) {

    @Transactional
    fun insights(userId: UUID, today: LocalDate = LocalDate.now()): InsightsResponse {
        val settings = categories.settings(userId)
        entries.catchUp(userId, today)
        val own = ENTRIES.USER_ID.eq(userId)
        val expense = own.and(ENTRIES.KIND.eq(MoneyKind.EXPENSE))
        val firstDay = dsl.select(DSL.min(ENTRIES.DAY)).from(ENTRIES).where(own).fetchSingle().value1()

        val days = dsl.select(ENTRIES.DAY, DSL.sum(ENTRIES.AMOUNT)).from(ENTRIES)
            .where(expense.and(ENTRIES.DAY.between(today.minusDays(YEAR_DAYS), today)))
            .groupBy(ENTRIES.DAY).orderBy(ENTRIES.DAY)
            .fetch { DayTotal(it.value1()!!, it.value2()!!) }

        val recentFrom = today.minusDays(TREND_DAYS - 1)
        val usualFrom = recentFrom.minusDays(TREND_DAYS * USUAL_PERIODS)
        val recent = categoryTotals(userId, recentFrom, today)
        val usual = categoryTotals(userId, usualFrom, recentFrom.minusDays(1))
        val trends = (recent.keys + usual.keys).map { id ->
            CategoryTrend(id, recent[id] ?: ZERO, (usual[id] ?: ZERO).divide(BigDecimal.valueOf(USUAL_PERIODS), 2, RoundingMode.HALF_UP))
        }.sortedByDescending { it.recent.max(it.usual) }

        return InsightsResponse(today, settings.currency, firstDay, forecast(userId, today, firstDay, settings.monthlyBudget), days, trends)
    }

    private fun forecast(userId: UUID, today: LocalDate, firstDay: LocalDate?, monthlyBudget: BigDecimal?): Forecast {
        val month = YearMonth.from(today)
        val from = month.atDay(1)
        val to = month.atEndOfMonth()
        fun total(kind: MoneyKind, start: LocalDate, end: LocalDate, onlyOnce: Boolean = false) =
            dsl.select(DSL.coalesce(DSL.sum(ENTRIES.AMOUNT), ZERO)).from(ENTRIES)
                .where(ENTRIES.USER_ID.eq(userId).and(ENTRIES.KIND.eq(kind)).and(ENTRIES.DAY.between(start, end)))
                .and(if (onlyOnce) ENTRIES.RECURRENCE_ID.isNull else DSL.noCondition())
                .fetchSingle().value1()!!

        val spent = total(MoneyKind.EXPENSE, from, today)
        val income = total(MoneyKind.INCOME, from, to)
        // Entries logged ahead, e.g. a recurrence's first, are to come as well as those recurrences will write.
        var upcoming = total(MoneyKind.EXPENSE, today.plusDays(1), to)
        var upcomingIncome = ZERO
        var saving = total(MoneyKind.SAVING, from, to) - total(MoneyKind.WITHDRAWAL, from, to)
        for (recurrence in dsl.selectFrom(RECURRENCES).where(RECURRENCES.USER_ID.eq(userId)).fetch()) {
            var n = recurrence.occurrences!!
            while (true) {
                val day = recurrence.repeatInterval!!.nth(recurrence.firstDay!!, n++)
                if (day.isAfter(to) || recurrence.endsOn?.let(day::isAfter) == true) break
                if (!day.isAfter(today)) continue
                when (recurrence.kind!!) {
                    MoneyKind.EXPENSE -> upcoming += recurrence.amount!!
                    MoneyKind.INCOME -> upcomingIncome += recurrence.amount!!
                    MoneyKind.SAVING -> saving += recurrence.amount!!
                    MoneyKind.WITHDRAWAL -> saving -= recurrence.amount!!
                }
            }
        }

        // The usual day: the spending logged once (not by a recurrence) over the last 90 days, or since the first entry.
        val paceFrom = maxOf(today.minusDays(PACE_DAYS - 1), firstDay ?: today)
        val paceDays = ChronoUnit.DAYS.between(paceFrom, today) + 1
        val dailyPace = total(MoneyKind.EXPENSE, paceFrom, today, onlyOnce = true).divide(BigDecimal.valueOf(paceDays), 2, RoundingMode.HALF_UP)
        val daysAfterToday = ChronoUnit.DAYS.between(today, to)
        val projected = spent + upcoming + dailyPace * BigDecimal.valueOf(daysAfterToday)

        val coming = income + upcomingIncome
        val fromIncome = coming.signum() > 0
        val available = if (fromIncome) coming else monthlyBudget
        val safePerDay = available?.let { (it - spent - upcoming - (if (fromIncome) saving else ZERO)).divide(BigDecimal.valueOf(daysAfterToday + 1), 2, RoundingMode.DOWN) }
        return Forecast(
            from, to, spent.setScale(2), upcoming.setScale(2), upcomingIncome.setScale(2), dailyPace,
            projected.setScale(2, RoundingMode.HALF_UP), saving.setScale(2), available?.setScale(2), fromIncome, safePerDay,
        )
    }

    private fun categoryTotals(userId: UUID, from: LocalDate, to: LocalDate): Map<UUID?, BigDecimal> =
        dsl.select(ENTRIES.CATEGORY_ID, DSL.sum(ENTRIES.AMOUNT)).from(ENTRIES)
            .where(ENTRIES.USER_ID.eq(userId).and(ENTRIES.KIND.eq(MoneyKind.EXPENSE)).and(ENTRIES.DAY.between(from, to)))
            .groupBy(ENTRIES.CATEGORY_ID)
            .fetch().associate { it.value1() to it.value2()!! }

    companion object {
        private val ZERO: BigDecimal = BigDecimal.ZERO.setScale(2)
        const val YEAR_DAYS = 370L
        const val TREND_DAYS = 30L
        /** The 30-day periods before the last 30 days that say what a category usually takes. */
        const val USUAL_PERIODS = 3L
        const val PACE_DAYS = 90L
    }
}
