package it.pieper.moneylog.money

import it.pieper.moneylog.jooq.tables.references.CATEGORIES
import it.pieper.moneylog.jooq.tables.references.ENTRIES
import it.pieper.moneylog.jooq.tables.references.PAYEES
import it.pieper.moneylog.jooq.tables.references.RECURRENCES
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

data class EntryRequest(
    val kind: MoneyKind = MoneyKind.EXPENSE,
    val day: LocalDate? = null,
    val amount: BigDecimal? = null,
    /** The payee, one of the account's own; or [payeeName], added if the account has none of that name. */
    val payeeId: UUID? = null,
    val payeeName: String? = null,
    /** What a payee added with the entry is. */
    val payeeKind: PayeeKind? = null,
    /** Left empty, the entry takes its payee's category. */
    val categoryId: UUID? = null,
    val payment: Payment? = null,
    val note: String? = null,
    /** On adding: the entry comes again at this interval, until [repeatUntil] if given. */
    val repeat: RepeatInterval? = null,
    val repeatUntil: LocalDate? = null,
    /** The PlaceLog visit it was spent on, by its id there. */
    val visitId: UUID? = null,
)

/** A row of a bank statement to import: its fingerprint, and the entry it becomes. */
data class ImportRow(val ref: String = "", val entry: EntryRequest = EntryRequest())

data class ImportRequest(val rows: List<ImportRow> = emptyList())

/** How many rows became entries, and how many were imported before and were left out. */
data class ImportResult(val imported: Int, val known: Int)

data class KnownRequest(val refs: List<String> = emptyList())

data class PayeeRef(val id: UUID, val name: String, val kind: PayeeKind)

data class EntryResponse(
    val id: UUID,
    val kind: MoneyKind,
    val day: LocalDate,
    val amount: BigDecimal,
    val payee: PayeeRef?,
    val categoryId: UUID?,
    val payment: Payment?,
    val note: String?,
    val recurrenceId: UUID?,
    val visitId: UUID? = null,
)

data class RecurrenceResponse(
    val id: UUID,
    val interval: RepeatInterval,
    val firstDay: LocalDate,
    /** The day the next entry is written, or null once it has ended. */
    val nextDay: LocalDate?,
    val endsOn: LocalDate?,
    val kind: MoneyKind,
    val amount: BigDecimal,
    val payee: PayeeRef?,
    val categoryId: UUID?,
    val note: String?,
)

data class TimelineResponse(val from: LocalDate, val to: LocalDate, val currency: String, val entries: List<EntryResponse>)

/** What the timeline shows, besides the period: only one kind, category or payee, or entries containing a text. */
data class TimelineFilter(
    val kind: MoneyKind? = null,
    val categoryId: UUID? = null,
    /** Entries without a category. */
    val uncategorized: Boolean = false,
    val payeeId: UUID? = null,
    val text: String? = null,
)

/**
 * The account's entries: what it spent and received, day by day. Recurring entries are written as
 * their days come, the next time the account looks at its money.
 */
@Service
class EntryService(
    private val dsl: DSLContext,
    private val categories: CategoryService,
    private val payees: PayeeService,
    private val budgetAlerts: BudgetAlertService,
) {

    @Transactional
    fun create(userId: UUID, request: EntryRequest): EntryResponse {
        categories.ensureSetUp(userId)
        val entry = normalize(userId, request)
        require(request.repeatUntil == null || request.repeat != null) { "Only a repeating entry has an end." }
        require(request.repeatUntil == null || !request.repeatUntil.isBefore(entry.day)) { "A repeating entry ends on or after its first day." }
        val recurrenceId = request.repeat?.let { interval ->
            UUID.randomUUID().also { id ->
                val now = now()
                dsl.insertInto(RECURRENCES)
                    .set(RECURRENCES.ID, id)
                    .set(RECURRENCES.USER_ID, userId)
                    .set(RECURRENCES.REPEAT_INTERVAL, interval)
                    .set(RECURRENCES.FIRST_DAY, entry.day)
                    .set(RECURRENCES.OCCURRENCES, 1)
                    .set(RECURRENCES.ENDS_ON, request.repeatUntil)
                    .set(RECURRENCES.KIND, entry.kind)
                    .set(RECURRENCES.AMOUNT, entry.amount)
                    .set(RECURRENCES.PAYEE_ID, entry.payeeId)
                    .set(RECURRENCES.CATEGORY_ID, entry.categoryId)
                    .set(RECURRENCES.PAYMENT, entry.payment)
                    .set(RECURRENCES.NOTE, entry.note)
                    .set(RECURRENCES.CREATED_AT, now)
                    .set(RECURRENCES.UPDATED_AT, now)
                    .execute()
            }
        }
        // The first entry is written at once, even for a day still to come; the next ones as they come.
        val id = insert(userId, entry, recurrenceId)
        if (!catchUp(userId)) budgetAlerts.check(userId)
        return responses(ENTRIES.ID.eq(id)).single()
    }

    /** Changes the one entry; a recurrence it came from writes the next ones as before. */
    @Transactional
    fun update(userId: UUID, id: UUID, request: EntryRequest): EntryResponse {
        val entry = normalize(userId, request)
        val updated = dsl.update(ENTRIES)
            .set(ENTRIES.KIND, entry.kind)
            .set(ENTRIES.DAY, entry.day)
            .set(ENTRIES.AMOUNT, entry.amount)
            .set(ENTRIES.PAYEE_ID, entry.payeeId)
            .set(ENTRIES.CATEGORY_ID, entry.categoryId)
            .set(ENTRIES.PAYMENT, entry.payment)
            .set(ENTRIES.NOTE, entry.note)
            .set(ENTRIES.VISIT_ID, entry.visitId)
            .set(ENTRIES.UPDATED_AT, now())
            .where(own(id, userId))
            .execute()
        if (updated != 1) throw notFound()
        budgetAlerts.check(userId)
        return responses(ENTRIES.ID.eq(id)).single()
    }

    @Transactional
    fun delete(userId: UUID, id: UUID) {
        if (dsl.deleteFrom(ENTRIES).where(own(id, userId)).execute() != 1) throw notFound()
    }

    @Transactional
    fun entry(userId: UUID, id: UUID): EntryResponse = responses(own(id, userId)).singleOrNull() ?: throw notFound()

    /** The entries of the days from [from] to [to], newest first. */
    @Transactional
    fun timeline(userId: UUID, from: LocalDate, to: LocalDate, filter: TimelineFilter = TimelineFilter()): TimelineResponse {
        validPeriod(from, to)
        catchUp(userId)
        var condition = ENTRIES.USER_ID.eq(userId).and(ENTRIES.DAY.between(from, to))
        filter.kind?.let { condition = condition.and(ENTRIES.KIND.eq(it)) }
        filter.categoryId?.let { condition = condition.and(ENTRIES.CATEGORY_ID.eq(it)) }
        if (filter.uncategorized) condition = condition.and(ENTRIES.CATEGORY_ID.isNull)
        filter.payeeId?.let { condition = condition.and(ENTRIES.PAYEE_ID.eq(it)) }
        filter.text?.trim()?.takeIf(String::isNotEmpty)?.let { text ->
            val pattern = "%" + text.lowercase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            condition = condition.and(DSL.lower(ENTRIES.NOTE).like(pattern, '\\').or(DSL.lower(PAYEES.NAME).like(pattern, '\\')))
        }
        return TimelineResponse(from, to, categories.settings(userId).currency, responses(condition))
    }

    /**
     * Imports the rows of a bank statement as entries, leaving out those imported before (by their
     * fingerprint), all at once or none. The budgets are checked once, after all.
     */
    @Transactional
    fun importRows(userId: UUID, request: ImportRequest): ImportResult {
        categories.ensureSetUp(userId)
        require(request.rows.size <= MAX_IMPORT) { "Import at most 5000 rows at a time." }
        request.rows.forEach { require(it.ref.matches(REF)) { "An imported row needs its fingerprint." } }
        val known = known(userId, request.rows.map(ImportRow::ref)).toMutableSet()
        var imported = 0
        for (row in request.rows) {
            if (!known.add(row.ref)) continue
            require(row.entry.repeat == null) { "An imported entry does not repeat." }
            insert(userId, normalize(userId, row.entry), null, row.ref)
            imported++
        }
        if (imported > 0) budgetAlerts.check(userId)
        return ImportResult(imported, request.rows.size - imported)
    }

    /** Which of the fingerprints [refs] belong to rows the account imported already. */
    @Transactional(readOnly = true)
    fun known(userId: UUID, refs: List<String>): Set<String> {
        require(refs.size <= MAX_IMPORT) { "Ask for at most 5000 rows at a time." }
        if (refs.isEmpty()) return emptySet()
        return dsl.select(ENTRIES.IMPORT_REF).from(ENTRIES)
            .where(ENTRIES.USER_ID.eq(userId).and(ENTRIES.IMPORT_REF.`in`(refs.distinct())))
            .fetchSet(ENTRIES.IMPORT_REF).filterNotNull().toSet()
    }

    /** Every entry the account has, newest first: to download them all. */
    @Transactional
    fun all(userId: UUID): List<EntryResponse> {
        catchUp(userId)
        return responses(ENTRIES.USER_ID.eq(userId))
    }

    /** Every day with an entry, for the calendar's marks. */
    @Transactional
    fun days(userId: UUID): List<LocalDate> {
        catchUp(userId)
        return dsl.selectDistinct(ENTRIES.DAY).from(ENTRIES).where(ENTRIES.USER_ID.eq(userId))
            .orderBy(ENTRIES.DAY).fetch(ENTRIES.DAY).filterNotNull()
    }

    @Transactional
    fun recurrences(userId: UUID): List<RecurrenceResponse> {
        catchUp(userId)
        return dsl.select(
            RECURRENCES.ID, RECURRENCES.REPEAT_INTERVAL, RECURRENCES.FIRST_DAY, RECURRENCES.OCCURRENCES, RECURRENCES.ENDS_ON,
            RECURRENCES.KIND, RECURRENCES.AMOUNT, PAYEES.ID, PAYEES.NAME, PAYEES.KIND, RECURRENCES.CATEGORY_ID, RECURRENCES.NOTE,
        )
            .from(RECURRENCES)
            .leftJoin(PAYEES).on(PAYEES.ID.eq(RECURRENCES.PAYEE_ID))
            .where(RECURRENCES.USER_ID.eq(userId))
            .orderBy(RECURRENCES.FIRST_DAY, RECURRENCES.ID)
            .fetch {
                val interval = it.value2()!!
                val next = interval.nth(it.value3()!!, it.value4()!!)
                RecurrenceResponse(
                    it.value1()!!, interval, it.value3()!!, next.takeUnless { day -> it.value5()?.let(day::isAfter) == true }, it.value5(),
                    it.value6()!!, it.value7()!!, it.value8()?.let { payeeId -> PayeeRef(payeeId, it.value9()!!, it.value10()!!) },
                    it.value11(), it.value12(),
                )
            }
    }

    /** Ends a recurrence: no entries are written any more; those written stay. */
    @Transactional
    fun stopRecurrence(userId: UUID, id: UUID) {
        if (dsl.deleteFrom(RECURRENCES).where(RECURRENCES.ID.eq(id).and(RECURRENCES.USER_ID.eq(userId))).execute() != 1) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "Recurring entry was not found.")
        }
    }

    /**
     * Writes the entries of the account's recurrences whose days have come, up to [today]. The rows
     * are locked, so two requests at once write each entry once. Says whether it wrote any, after
     * which the budgets were checked.
     */
    fun catchUp(userId: UUID, today: LocalDate = LocalDate.now()): Boolean {
        var wrote = false
        val due = dsl.selectFrom(RECURRENCES).where(RECURRENCES.USER_ID.eq(userId)).forUpdate().fetch()
        for (recurrence in due) {
            val interval = recurrence.repeatInterval!!
            val first = recurrence.firstDay!!
            var occurrences = recurrence.occurrences!!
            val start = occurrences
            while (occurrences - start < MAX_CATCH_UP) {
                val day = interval.nth(first, occurrences)
                if (day.isAfter(today) || recurrence.endsOn?.let(day::isAfter) == true) break
                insert(
                    userId,
                    Normalized(recurrence.kind!!, day, recurrence.amount!!, recurrence.payeeId, recurrence.categoryId, recurrence.payment, recurrence.note),
                    recurrence.id,
                )
                occurrences++
            }
            if (occurrences != start) {
                wrote = true
                dsl.update(RECURRENCES).set(RECURRENCES.OCCURRENCES, occurrences).where(RECURRENCES.ID.eq(recurrence.id)).execute()
            }
        }
        if (wrote) budgetAlerts.check(userId, today)
        return wrote
    }

    private fun insert(userId: UUID, entry: Normalized, recurrenceId: UUID?, importRef: String? = null): UUID {
        val id = UUID.randomUUID()
        val now = now()
        dsl.insertInto(ENTRIES)
            .set(ENTRIES.ID, id)
            .set(ENTRIES.USER_ID, userId)
            .set(ENTRIES.KIND, entry.kind)
            .set(ENTRIES.DAY, entry.day)
            .set(ENTRIES.AMOUNT, entry.amount)
            .set(ENTRIES.PAYEE_ID, entry.payeeId)
            .set(ENTRIES.CATEGORY_ID, entry.categoryId)
            .set(ENTRIES.PAYMENT, entry.payment)
            .set(ENTRIES.NOTE, entry.note)
            .set(ENTRIES.RECURRENCE_ID, recurrenceId)
            .set(ENTRIES.VISIT_ID, entry.visitId)
            .set(ENTRIES.IMPORT_REF, importRef)
            .set(ENTRIES.CREATED_AT, now)
            .set(ENTRIES.UPDATED_AT, now)
            .execute()
        return id
    }

    private fun responses(condition: Condition): List<EntryResponse> =
        dsl.select(
            ENTRIES.ID, ENTRIES.KIND, ENTRIES.DAY, ENTRIES.AMOUNT, PAYEES.ID, PAYEES.NAME, PAYEES.KIND,
            ENTRIES.CATEGORY_ID, ENTRIES.PAYMENT, ENTRIES.NOTE, ENTRIES.RECURRENCE_ID, ENTRIES.VISIT_ID,
        )
            .from(ENTRIES)
            .leftJoin(PAYEES).on(PAYEES.ID.eq(ENTRIES.PAYEE_ID))
            .where(condition)
            .orderBy(ENTRIES.DAY.desc(), ENTRIES.CREATED_AT.desc(), ENTRIES.ID)
            .fetch {
                EntryResponse(
                    it.value1()!!, it.value2()!!, it.value3()!!, it.value4()!!,
                    it.value5()?.let { payeeId -> PayeeRef(payeeId, it.value6()!!, it.value7()!!) },
                    it.value8(), it.value9(), it.value10(), it.value11(), it.value12(),
                )
            }

    private fun normalize(userId: UUID, request: EntryRequest): Normalized {
        val day = requireNotNull(request.day) { "An entry needs a day." }
        require(!day.isAfter(LocalDate.now().plusYears(1))) { "An entry is at most a year ahead." }
        val amount = validAmount(request.amount)
        require(request.kind.categorized || request.categoryId == null) { "Money put aside or taken back has no category." }
        request.categoryId?.let { categories.ownOfKind(userId, it, request.kind) }
        val payeeId = payees.resolve(userId, request.payeeId, request.payeeName, request.payeeKind, request.categoryId)
        // Without a category of its own, the entry takes its payee's; with one, a payee without one learns it.
        val categoryId = request.categoryId
            ?: payeeId?.let(payees::defaultCategory)?.takeIf { dsl.fetchExists(CATEGORIES, CATEGORIES.ID.eq(it).and(CATEGORIES.KIND.eq(request.kind))) }
        if (payeeId != null && request.categoryId != null) payees.learnCategory(payeeId, request.categoryId)
        return Normalized(request.kind, day, amount, payeeId, categoryId, request.payment, validNote(request.note), request.visitId)
    }

    private data class Normalized(
        val kind: MoneyKind,
        val day: LocalDate,
        val amount: BigDecimal,
        val payeeId: UUID?,
        val categoryId: UUID?,
        val payment: Payment?,
        val note: String?,
        /** Only an entry logged once has a visit; the entries of a recurrence have none. */
        val visitId: UUID? = null,
    )

    private fun own(id: UUID, userId: UUID): Condition = ENTRIES.ID.eq(id).and(ENTRIES.USER_ID.eq(userId))

    private fun notFound() = ResponseStatusException(HttpStatus.NOT_FOUND, "Entry was not found.")

    private fun now() = OffsetDateTime.now(ZoneOffset.UTC)

    companion object {
        /** The most entries one recurrence writes at once, e.g. a weekly one begun long ago. */
        const val MAX_CATCH_UP = 520

        /** The most rows of a bank statement imported at once: a few years of an account. */
        const val MAX_IMPORT = 5000

        /** A row's fingerprint: the hex of a hash. */
        private val REF = Regex("^[0-9a-f]{16,64}$")

        /** At most a little over a year at a time. */
        fun validPeriod(from: LocalDate, to: LocalDate) {
            require(!to.isBefore(from)) { "A period ends on or after its first day." }
            require(ChronoUnit.DAYS.between(from, to) <= 400) { "A period is at most a year." }
        }
    }
}
