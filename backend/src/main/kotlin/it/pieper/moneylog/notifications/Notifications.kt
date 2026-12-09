package it.pieper.moneylog.notifications

import it.pieper.moneylog.auth.security.userId
import it.pieper.moneylog.jooq.tables.references.NOTIFICATIONS
import org.jooq.DSLContext
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.UUID

/** What an account can be told; the database lists the same. */
enum class NotificationType {
    /** A version of the terms the account accepted was withdrawn before it came into force; [NotificationResponse.subject] is its date. */
    TERMS_WITHDRAWN,
    /**
     * The month's spending reached a share of a budget; [NotificationResponse.subject] is the month, the
     * share (80 or 100) and the category's id, empty for the account's own budget: `2026-12|80|<id>`.
     */
    BUDGET_REACHED,
}

data class NotificationResponse(
    val id: UUID,
    val type: NotificationType,
    /** What it is about, e.g. the date of a withdrawn version of the terms. */
    val subject: String?,
    val read: Boolean,
    val createdAt: OffsetDateTime,
)

/** The notifications of the bell menu: each account's own, newest first, until it throws them away. */
@Service
class NotificationService(private val dsl: DSLContext) {
    @Transactional(readOnly = true)
    fun list(userId: UUID): List<NotificationResponse> =
        dsl.selectFrom(NOTIFICATIONS)
            .where(NOTIFICATIONS.USER_ID.eq(userId))
            .orderBy(NOTIFICATIONS.CREATED_AT.desc())
            .limit(LISTED)
            .fetch { NotificationResponse(it.id!!, NotificationType.valueOf(it.type!!), it.subject, it.readAt != null, it.createdAt!!) }

    @Transactional
    fun markAllRead(userId: UUID) {
        dsl.update(NOTIFICATIONS)
            .set(NOTIFICATIONS.READ_AT, now())
            .where(NOTIFICATIONS.USER_ID.eq(userId), NOTIFICATIONS.READ_AT.isNull)
            .execute()
    }

    @Transactional
    fun dismissAll(userId: UUID) {
        dsl.deleteFrom(NOTIFICATIONS).where(NOTIFICATIONS.USER_ID.eq(userId)).execute()
    }

    /** Tells each account in [userIds] that the version of the terms of [version] it accepted was withdrawn before coming into force. */
    fun termsWithdrawn(userIds: Collection<UUID>, version: LocalDate) =
        userIds.forEach { insert(it, NotificationType.TERMS_WITHDRAWN, version.toString()) }

    /** Tells the account that its spending of [month] reached [level] % of a category's budget, or of its own without [categoryId]. */
    fun budgetReached(userId: UUID, month: YearMonth, level: Int, categoryId: UUID?) =
        insert(userId, NotificationType.BUDGET_REACHED, "$month|$level|${categoryId ?: ""}")

    private fun insert(userId: UUID, type: NotificationType, subject: String?) {
        dsl.insertInto(NOTIFICATIONS)
            .set(NOTIFICATIONS.ID, UUID.randomUUID())
            .set(NOTIFICATIONS.USER_ID, userId)
            .set(NOTIFICATIONS.TYPE, type.name)
            .set(NOTIFICATIONS.SUBJECT, subject?.take(SUBJECT_LENGTH))
            .set(NOTIFICATIONS.CREATED_AT, now())
            .execute()
    }

    private fun now() = OffsetDateTime.now(ZoneOffset.UTC)

    private companion object {
        const val LISTED = 50
        const val SUBJECT_LENGTH = 600
    }
}

@RestController
@RequestMapping("/api/notifications")
class NotificationController(private val notifications: NotificationService) {
    @GetMapping
    fun list(@AuthenticationPrincipal jwt: Jwt) = notifications.list(jwt.userId())

    @PostMapping("/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun markAllRead(@AuthenticationPrincipal jwt: Jwt) = notifications.markAllRead(jwt.userId())

    /** Throws the notifications away. */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun dismissAll(@AuthenticationPrincipal jwt: Jwt) = notifications.dismissAll(jwt.userId())
}
