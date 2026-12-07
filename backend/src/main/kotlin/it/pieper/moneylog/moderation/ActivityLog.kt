package it.pieper.moneylog.moderation

import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.security.userId
import it.pieper.moneylog.jooq.tables.references.ACTIVITY_LOG
import it.pieper.moneylog.jooq.tables.references.USERS
import it.pieper.moneylog.PageResponse
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** What the log keeps: everything public or shared, nothing private. */
enum class ActivityAction {
    ACCOUNT_CREATED, ACCOUNT_DELETED, ROLE_CHANGED,
    EMAIL_BLOCK_ADDED, EMAIL_BLOCK_CHANGED, EMAIL_BLOCK_REMOVED,
    /** The sister app gave out what an account here holds, while the two could not ask each other. */
    PEER_CONFLICT,
}

enum class ActivityTarget { USER, EMAIL_BLOCK }

data class ActivityEntryResponse(
    val id: UUID,
    /** The account, as long as it exists; null also for visitors. */
    val actor: String?,
    val action: ActivityAction,
    val targetType: ActivityTarget,
    val targetId: UUID?,
    val targetLabel: String?,
    val detail: String?,
    val createdAt: OffsetDateTime,
)

/** Writes the log, in the transaction of what it records, so an entry stands only for what happened. */
@Service
class ActivityLog(private val dsl: DSLContext) {
    fun record(
        actorId: UUID?,
        action: ActivityAction,
        targetType: ActivityTarget,
        targetId: UUID? = null,
        targetLabel: String? = null,
        detail: String? = null,
    ) {
        val log = ACTIVITY_LOG
        val actorName = actorId?.let { dsl.select(USERS.USERNAME).from(USERS).where(USERS.ID.eq(it)).fetchOne(USERS.USERNAME) }
        dsl.insertInto(log)
            .set(log.ID, UUID.randomUUID())
            .set(log.ACTOR_ID, actorId)
            .set(log.ACTOR_NAME, actorName)
            .set(log.ACTION, action.name)
            .set(log.TARGET_TYPE, targetType.name)
            .set(log.TARGET_ID, targetId)
            .set(log.TARGET_LABEL, targetLabel?.take(LABEL_LENGTH))
            .set(log.DETAIL, detail?.take(LABEL_LENGTH))
            .set(log.CREATED_AT, OffsetDateTime.now(ZoneOffset.UTC))
            .execute()
    }

    private companion object {
        const val LABEL_LENGTH = 600
    }
}

/** The log as the administrator and the moderators read it. */
@Service
class ActivityLogQuery(private val userStore: UserStore, private val dsl: DSLContext) {
    @Transactional(readOnly = true)
    fun list(
        userId: UUID,
        action: ActivityAction?,
        target: ActivityTarget?,
        actor: String,
        query: String,
        from: LocalDate?,
        to: LocalDate?,
        page: Int,
        size: Int,
    ): PageResponse<ActivityEntryResponse> {
        userStore.requireStaff(userId)
        val log = ACTIVITY_LOG
        val conditions = buildList<Condition> {
            action?.let { add(log.ACTION.eq(it.name)) }
            target?.let { add(log.TARGET_TYPE.eq(it.name)) }
            actor.trim().takeIf(String::isNotEmpty)?.let { add(log.ACTOR_NAME.containsIgnoreCase(it)) }
            query.trim().takeIf(String::isNotEmpty)?.let {
                add(log.TARGET_LABEL.containsIgnoreCase(it).or(log.DETAIL.containsIgnoreCase(it)))
            }
            from?.let { add(log.CREATED_AT.ge(it.atStartOfDay().atOffset(ZoneOffset.UTC))) }
            to?.let { add(log.CREATED_AT.lt(it.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC))) }
        }
        val where = DSL.and(conditions)
        val pageSize = size.coerceIn(1, 100)
        val current = page.coerceAtLeast(1)
        val total = dsl.fetchCount(log, where).toLong()
        val items = dsl.selectFrom(log).where(where)
            .orderBy(log.CREATED_AT.desc(), log.ID)
            .limit(pageSize).offset((current - 1) * pageSize)
            .fetch {
                ActivityEntryResponse(
                    it.id!!, it.actorName, ActivityAction.valueOf(it.action!!), ActivityTarget.valueOf(it.targetType!!),
                    it.targetId, it.targetLabel, it.detail, it.createdAt!!,
                )
            }
        return PageResponse(items, current, pageSize, total, ((total + pageSize - 1) / pageSize).toInt())
    }
}

@RestController
class ActivityLogController(private val log: ActivityLogQuery) {
    @GetMapping("/api/admin/activity")
    fun list(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestParam(required = false) action: ActivityAction?,
        @RequestParam(required = false) target: ActivityTarget?,
        @RequestParam(defaultValue = "") actor: String,
        @RequestParam(defaultValue = "") q: String,
        @RequestParam(required = false) from: LocalDate?,
        @RequestParam(required = false) to: LocalDate?,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "50") size: Int,
    ): PageResponse<ActivityEntryResponse> = log.list(jwt.userId(), action, target, actor, q, from, to, page, size)
}
