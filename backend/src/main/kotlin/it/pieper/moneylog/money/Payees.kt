package it.pieper.moneylog.money

import it.pieper.moneylog.jooq.tables.references.ENTRIES
import it.pieper.moneylog.jooq.tables.references.PAYEES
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
import java.util.UUID

data class PayeeRequest(
    val name: String = "",
    val kind: PayeeKind = PayeeKind.STORE,
    /** The category an entry here takes unless another is chosen. */
    val categoryId: UUID? = null,
    val note: String? = null,
)

data class PayeeResponse(
    val id: UUID,
    val name: String,
    val kind: PayeeKind,
    val categoryId: UUID?,
    val note: String?,
    /** How many entries name it, what was spent there in all, and on which day last. */
    val entries: Int = 0,
    val spent: BigDecimal = BigDecimal.ZERO,
    val lastDay: LocalDate? = null,
)

/**
 * Where an account spends its money or gets it from: a store, a restaurant, a shop online, a service,
 * a person. Each account keeps its own; an entry names one, or one is added with the entry.
 */
@Service
class PayeeService(private val dsl: DSLContext, private val categories: CategoryService) {

    @Transactional(readOnly = true)
    fun payees(userId: UUID): List<PayeeResponse> = responses(PAYEES.USER_ID.eq(userId))

    @Transactional
    fun create(userId: UUID, request: PayeeRequest): PayeeResponse {
        val name = validName(userId, request.name, null)
        request.categoryId?.let { categories.kindOf(userId, it) }
        val id = UUID.randomUUID()
        val now = now()
        dsl.insertInto(PAYEES)
            .set(PAYEES.ID, id)
            .set(PAYEES.USER_ID, userId)
            .set(PAYEES.NAME, name)
            .set(PAYEES.KIND, request.kind)
            .set(PAYEES.CATEGORY_ID, request.categoryId)
            .set(PAYEES.NOTE, validNote(request.note))
            .set(PAYEES.CREATED_AT, now)
            .set(PAYEES.UPDATED_AT, now)
            .execute()
        return responses(PAYEES.ID.eq(id)).single()
    }

    @Transactional
    fun update(userId: UUID, id: UUID, request: PayeeRequest): PayeeResponse {
        val name = validName(userId, request.name, id)
        request.categoryId?.let { categories.kindOf(userId, it) }
        val updated = dsl.update(PAYEES)
            .set(PAYEES.NAME, name)
            .set(PAYEES.KIND, request.kind)
            .set(PAYEES.CATEGORY_ID, request.categoryId)
            .set(PAYEES.NOTE, validNote(request.note))
            .set(PAYEES.UPDATED_AT, now())
            .where(own(id, userId))
            .execute()
        if (updated != 1) throw notFound()
        return responses(PAYEES.ID.eq(id)).single()
    }

    /** Its entries stay, without a payee. */
    @Transactional
    fun delete(userId: UUID, id: UUID) {
        if (dsl.deleteFrom(PAYEES).where(own(id, userId)).execute() != 1) throw notFound()
    }

    /**
     * The payee of an entry: the one of [id], or the one called [name], added with [kind] and
     * [categoryId] if the account has none of that name yet. Null when neither is given.
     */
    fun resolve(userId: UUID, id: UUID?, name: String?, kind: PayeeKind?, categoryId: UUID?): UUID? {
        if (id != null) {
            if (!dsl.fetchExists(PAYEES, own(id, userId))) throw notFound()
            return id
        }
        val trimmed = name?.trim()?.takeIf(String::isNotEmpty) ?: return null
        dsl.select(PAYEES.ID).from(PAYEES)
            .where(PAYEES.USER_ID.eq(userId).and(DSL.lower(PAYEES.NAME).eq(trimmed.lowercase())))
            .fetchOne()?.value1()?.let { return it }
        return create(userId, PayeeRequest(trimmed, kind ?: PayeeKind.STORE, categoryId)).id
    }

    /** The category an entry at [payeeId] takes unless another is chosen. */
    fun defaultCategory(payeeId: UUID): UUID? =
        dsl.select(PAYEES.CATEGORY_ID).from(PAYEES).where(PAYEES.ID.eq(payeeId)).fetchOne()?.value1()

    /** Lets the payee remember [categoryId] as its own, if it has none yet. */
    fun learnCategory(payeeId: UUID, categoryId: UUID) {
        dsl.update(PAYEES).set(PAYEES.CATEGORY_ID, categoryId)
            .where(PAYEES.ID.eq(payeeId).and(PAYEES.CATEGORY_ID.isNull))
            .execute()
    }

    private fun responses(condition: Condition): List<PayeeResponse> {
        val expense = ENTRIES.KIND.eq(MoneyKind.EXPENSE)
        val stats = DSL.select(
            ENTRIES.PAYEE_ID,
            DSL.count().`as`("entries"),
            DSL.sum(DSL.`when`(expense, ENTRIES.AMOUNT).otherwise(BigDecimal.ZERO)).`as`("spent"),
            DSL.max(ENTRIES.DAY).`as`("last_day"),
        ).from(ENTRIES).groupBy(ENTRIES.PAYEE_ID).asTable("stats")
        val payeeId = stats.field(ENTRIES.PAYEE_ID)!!
        return dsl.select(
            PAYEES.ID, PAYEES.NAME, PAYEES.KIND, PAYEES.CATEGORY_ID, PAYEES.NOTE,
            stats.field("entries", Int::class.java), stats.field("spent", BigDecimal::class.java), stats.field("last_day", LocalDate::class.java),
        )
            .from(PAYEES)
            .leftJoin(stats).on(payeeId.eq(PAYEES.ID))
            .where(condition)
            .orderBy(DSL.lower(PAYEES.NAME), PAYEES.ID)
            .fetch {
                PayeeResponse(it.value1()!!, it.value2()!!, it.value3()!!, it.value4(), it.value5(), it.value6() ?: 0, it.value7() ?: BigDecimal.ZERO, it.value8())
            }
    }

    private fun validName(userId: UUID, name: String, id: UUID?): String {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty() && trimmed.length <= 200) { "A payee needs a name of at most 200 characters." }
        val sameName = PAYEES.USER_ID.eq(userId).and(DSL.lower(PAYEES.NAME).eq(trimmed.lowercase()))
            .and(id?.let(PAYEES.ID::ne) ?: DSL.noCondition())
        if (dsl.fetchExists(PAYEES, sameName)) throw ResponseStatusException(HttpStatus.CONFLICT, "A payee of this name exists already.")
        return trimmed
    }

    private fun own(id: UUID, userId: UUID): Condition = PAYEES.ID.eq(id).and(PAYEES.USER_ID.eq(userId))

    private fun notFound() = ResponseStatusException(HttpStatus.NOT_FOUND, "Payee was not found.")

    private fun now() = OffsetDateTime.now(ZoneOffset.UTC)
}
