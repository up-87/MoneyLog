package it.pieper.moneylog.money

import it.pieper.moneylog.jooq.tables.references.BUDGET_ALERTS
import it.pieper.moneylog.jooq.tables.references.CATEGORIES
import it.pieper.moneylog.jooq.tables.references.ENTRIES
import it.pieper.moneylog.jooq.tables.references.MONEY_SETTINGS
import it.pieper.moneylog.notifications.NotificationService
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.UUID

/**
 * Tells an account in the bell when what it spent this month reaches 80 % and then 100 % of a
 * category's budget or of its own: each once a month, even when the notification was thrown away.
 * Only the month going on counts; entries logged for months past or to come tell nothing.
 */
@Service
class BudgetAlertService(private val dsl: DSLContext, private val notifications: NotificationService) {

    /** Runs in the transaction that changed the entries, after the change. */
    fun check(userId: UUID, today: LocalDate = LocalDate.now()) {
        val settings = dsl.select(MONEY_SETTINGS.MONTHLY_BUDGET, MONEY_SETTINGS.BUDGET_ALERTS).from(MONEY_SETTINGS)
            .where(MONEY_SETTINGS.USER_ID.eq(userId)).fetchOne() ?: return
        if (settings.value2() != true) return
        val month = YearMonth.from(today)
        val spent = dsl.select(ENTRIES.CATEGORY_ID, DSL.sum(ENTRIES.AMOUNT)).from(ENTRIES)
            .where(ENTRIES.USER_ID.eq(userId).and(ENTRIES.KIND.eq(MoneyKind.EXPENSE)).and(ENTRIES.DAY.between(month.atDay(1), month.atEndOfMonth())))
            .groupBy(ENTRIES.CATEGORY_ID)
            .fetch().associate { it.value1() to it.value2()!! }
        if (spent.isEmpty()) return

        settings.value1()?.let { budget -> alert(userId, month, null, spent.values.fold(BigDecimal.ZERO, BigDecimal::add), budget) }
        dsl.select(CATEGORIES.ID, CATEGORIES.MONTHLY_BUDGET).from(CATEGORIES)
            .where(CATEGORIES.USER_ID.eq(userId).and(CATEGORIES.KIND.eq(MoneyKind.EXPENSE)).and(CATEGORIES.MONTHLY_BUDGET.isNotNull))
            .fetch()
            .forEach { alert(userId, month, it.value1()!!, spent[it.value1()] ?: return@forEach, it.value2()!!) }
    }

    /** Tells the highest share newly reached; a jump past both tells only 100 %, and 80 % never comes after. */
    private fun alert(userId: UUID, month: YearMonth, categoryId: UUID?, spent: BigDecimal, budget: BigDecimal) {
        val newly = LEVELS.filter { spent * HUNDRED >= budget * BigDecimal.valueOf(it.toLong()) }.filter { level ->
            dsl.insertInto(BUDGET_ALERTS)
                .set(BUDGET_ALERTS.USER_ID, userId)
                .set(BUDGET_ALERTS.SCOPE, categoryId?.toString() ?: ACCOUNT)
                .set(BUDGET_ALERTS.PERIOD, month.toString())
                .set(BUDGET_ALERTS.SHARE, level.toShort())
                .set(BUDGET_ALERTS.CREATED_AT, OffsetDateTime.now(ZoneOffset.UTC))
                .onConflictDoNothing()
                .execute() == 1
        }
        newly.maxOrNull()?.let { notifications.budgetReached(userId, month, it, categoryId) }
    }

    private companion object {
        val LEVELS = listOf(80, 100)
        val HUNDRED: BigDecimal = BigDecimal.valueOf(100)
        const val ACCOUNT = "ACCOUNT"
    }
}
