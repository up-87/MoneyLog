package it.pieper.moneylog.money

import java.math.BigDecimal
import java.time.LocalDate

/**
 * Whether money is spent or received, or put aside (into savings, a depot, a savings plan) or taken
 * back from there: what is put aside is neither spent nor received, it stays one's own.
 */
enum class MoneyKind {
    EXPENSE, INCOME, SAVING, WITHDRAWAL;

    /** Only spending and income have categories. */
    val categorized: Boolean get() = this == EXPENSE || this == INCOME
}

/** What kind of place or party a payee is. */
enum class PayeeKind { STORE, RESTAURANT, ONLINE, SERVICE, TRAVEL, PERSON, OTHER }

/** How an entry was paid. */
enum class Payment { CASH, CARD, TRANSFER, DIRECT_DEBIT, OTHER }

/** How often a recurring entry comes again. */
enum class RepeatInterval {
    WEEKLY, MONTHLY, QUARTERLY, YEARLY;

    /**
     * The day of the [n]-th entry (from 0) of a recurrence that began on [first]. Counted from the
     * first day each time, so an entry of the 31st falls on the last day of shorter months and comes
     * back to the 31st after them.
     */
    fun nth(first: LocalDate, n: Int): LocalDate = when (this) {
        WEEKLY -> first.plusWeeks(n.toLong())
        MONTHLY -> first.plusMonths(n.toLong())
        QUARTERLY -> first.plusMonths(3L * n)
        YEARLY -> first.plusYears(n.toLong())
    }
}

/** The slots of the chart palette a category is drawn in; the frontend has a light and a dark step of each. */
val CATEGORY_COLORS = listOf("blue", "orange", "aqua", "yellow", "magenta", "green", "violet", "red", "gray")

/**
 * The categories every account starts with, in this order, each in a slot of its own so the charts
 * never show two the same: named in the reader's language until renamed.
 */
val PRESET_CATEGORIES: List<Triple<MoneyKind, String, String>> = listOf(
    Triple(MoneyKind.EXPENSE, "GROCERIES", "blue"),
    Triple(MoneyKind.EXPENSE, "DINING", "orange"),
    Triple(MoneyKind.EXPENSE, "HOUSING", "aqua"),
    Triple(MoneyKind.EXPENSE, "TRANSPORT", "yellow"),
    Triple(MoneyKind.EXPENSE, "SHOPPING", "magenta"),
    Triple(MoneyKind.EXPENSE, "HEALTH", "green"),
    Triple(MoneyKind.EXPENSE, "LEISURE", "violet"),
    Triple(MoneyKind.EXPENSE, "TRAVEL", "red"),
    Triple(MoneyKind.EXPENSE, "OTHER", "gray"),
    Triple(MoneyKind.INCOME, "SALARY", "green"),
    Triple(MoneyKind.INCOME, "GIFTS", "violet"),
    Triple(MoneyKind.INCOME, "OTHER_INCOME", "gray"),
)

/** The most an amount may be: a little under a trillion. */
private val MAX_AMOUNT = BigDecimal("999999999999.99")

/** An amount as it is kept: above zero, with at most two decimals. */
fun validAmount(amount: BigDecimal?): BigDecimal {
    require(amount != null && amount.signum() > 0) { "An amount must be above zero." }
    require(amount <= MAX_AMOUNT) { "An amount must be less than a trillion." }
    require(amount.stripTrailingZeros().scale() <= 2) { "An amount has at most two decimals." }
    return amount.setScale(2)
}

/** A text that may be left empty, trimmed. */
fun optionalText(text: String?): String? = text?.trim()?.takeIf(String::isNotEmpty)

/** A note, at most 2000 characters. */
fun validNote(text: String?): String? = optionalText(text).also {
    require(it == null || it.length <= 2000) { "A note has at most 2000 characters." }
}
