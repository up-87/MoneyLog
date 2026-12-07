package it.pieper.moneylog.moderation

import it.pieper.moneylog.auth.persistence.Role
import it.pieper.moneylog.auth.persistence.User
import it.pieper.moneylog.jooq.tables.records.EmailBlocksRecord
import it.pieper.moneylog.jooq.tables.references.EMAIL_BLOCKS
import it.pieper.moneylog.jooq.tables.references.USERS
import org.jooq.DSLContext
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Email patterns: `*` stands for any characters, `?` for one, and capitals do not matter. */
object EmailPattern {
    /** The pattern in lower case; refused unless it reads like an address with a concrete domain ending. */
    fun normalized(pattern: String): String {
        val value = pattern.trim().lowercase()
        val parts = value.split('@')
        val ending = parts.last().substringAfterLast('.', "")
        require(
            value.length <= MAX_LENGTH && value.none(Char::isWhitespace) && parts.size == 2 && parts[0].isNotEmpty() &&
                ending.isNotEmpty() && ending.none { it == '*' || it == '?' },
        ) { "A pattern looks like name@example.com, with * for any characters and ? for one, and ends in a concrete domain ending." }
        return value
    }

    /** Whether the address fits the pattern; backs up to the last * only, so no pattern can take long. */
    fun matches(pattern: String, email: String): Boolean {
        val address = email.trim().lowercase()
        var inPattern = 0
        var inAddress = 0
        var star = -1
        var afterStar = 0
        while (inAddress < address.length) {
            when {
                inPattern < pattern.length && pattern[inPattern] == '*' -> {
                    star = inPattern++
                    afterStar = inAddress
                }
                inPattern < pattern.length && (pattern[inPattern] == '?' || pattern[inPattern] == address[inAddress]) -> {
                    inPattern++
                    inAddress++
                }
                star >= 0 -> {
                    inPattern = star + 1
                    inAddress = ++afterStar
                }
                else -> return false
            }
        }
        while (inPattern < pattern.length && pattern[inPattern] == '*') inPattern++
        return inPattern == pattern.length
    }

    private const val MAX_LENGTH = 255
}

data class EmailBlockRequest(val pattern: String, val note: String? = null, val expiresAt: OffsetDateTime? = null)

data class EmailBlockResponse(
    val id: UUID,
    val pattern: String,
    val note: String?,
    val expiresAt: OffsetDateTime?,
    /** Who added it, as long as the account exists. */
    val createdBy: String?,
    val createdAt: OffsetDateTime,
    /** How many existing accounts have a fitting address; they stay as they are. */
    val matchingAccounts: Int,
)

/** The addresses that cannot register or be changed to. */
@Service
class EmailBlocks(private val log: ActivityLog, private val dsl: DSLContext) {
    private val blocks = EMAIL_BLOCKS

    @Transactional(readOnly = true)
    fun blocked(email: String): Boolean {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        return dsl.select(blocks.PATTERN).from(blocks)
            .where(blocks.EXPIRES_AT.isNull.or(blocks.EXPIRES_AT.gt(now)))
            .fetch(blocks.PATTERN)
            .any { EmailPattern.matches(it!!, email) }
    }

    @Transactional(readOnly = true)
    fun list(): List<EmailBlockResponse> {
        val emails = emails()
        val names = names()
        return dsl.selectFrom(blocks).orderBy(blocks.PATTERN).fetch { it.response(emails, names) }
    }

    /** Adds a pattern; one already there stays as it is. */
    @Transactional
    fun add(actorId: UUID, request: EmailBlockRequest): EmailBlockResponse {
        val pattern = EmailPattern.normalized(request.pattern)
        val note = note(request.note)
        val existing = dsl.select(blocks.ID).from(blocks).where(blocks.PATTERN.eq(pattern)).fetchOne(blocks.ID)
        val id = existing ?: UUID.randomUUID().also {
            val now = OffsetDateTime.now(ZoneOffset.UTC)
            dsl.insertInto(blocks)
                .set(blocks.ID, it)
                .set(blocks.PATTERN, pattern)
                .set(blocks.NOTE, note)
                .set(blocks.EXPIRES_AT, request.expiresAt)
                .set(blocks.CREATED_BY, actorId)
                .set(blocks.CREATED_AT, now)
                .set(blocks.UPDATED_AT, now)
                .execute()
            log.record(actorId, ActivityAction.EMAIL_BLOCK_ADDED, ActivityTarget.EMAIL_BLOCK, it, pattern, note)
        }
        return one(id)
    }

    @Transactional
    fun update(actorId: UUID, id: UUID, request: EmailBlockRequest): EmailBlockResponse {
        val pattern = EmailPattern.normalized(request.pattern)
        val note = note(request.note)
        require(!dsl.fetchExists(blocks, blocks.PATTERN.eq(pattern).and(blocks.ID.ne(id)))) { "This pattern is already on the list." }
        val updated = dsl.update(blocks)
            .set(blocks.PATTERN, pattern)
            .set(blocks.NOTE, note)
            .set(blocks.EXPIRES_AT, request.expiresAt)
            .set(blocks.UPDATED_AT, OffsetDateTime.now(ZoneOffset.UTC))
            .where(blocks.ID.eq(id))
            .execute()
        if (updated != 1) throw ResponseStatusException(HttpStatus.NOT_FOUND, "Blocked address was not found.")
        log.record(actorId, ActivityAction.EMAIL_BLOCK_CHANGED, ActivityTarget.EMAIL_BLOCK, id, pattern, note)
        return one(id)
    }

    @Transactional
    fun remove(actorId: UUID, id: UUID) {
        val pattern = dsl.deleteFrom(blocks).where(blocks.ID.eq(id)).returning(blocks.PATTERN).fetchOne(blocks.PATTERN)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Blocked address was not found.")
        log.record(actorId, ActivityAction.EMAIL_BLOCK_REMOVED, ActivityTarget.EMAIL_BLOCK, id, pattern)
    }

    private fun one(id: UUID): EmailBlockResponse =
        dsl.selectFrom(blocks).where(blocks.ID.eq(id)).fetchSingle().response(emails(), names())

    private fun emails() = dsl.select(USERS.EMAIL).from(USERS).where(USERS.EMAIL.isNotNull).fetch(USERS.EMAIL).filterNotNull()

    private fun names(): Map<UUID?, String?> = dsl.select(USERS.ID, USERS.USERNAME).from(USERS).fetchMap(USERS.ID, USERS.USERNAME)

    private fun note(note: String?): String? {
        val trimmed = note?.trim()?.takeIf(String::isNotEmpty)
        require(trimmed == null || trimmed.length <= 500) { "A note has at most 500 characters." }
        return trimmed
    }

    private fun EmailBlocksRecord.response(emails: List<String>, names: Map<UUID?, String?>) = EmailBlockResponse(
        id!!, pattern!!, note, expiresAt, names[createdBy], createdAt!!, emails.count { EmailPattern.matches(pattern!!, it) },
    )
}
