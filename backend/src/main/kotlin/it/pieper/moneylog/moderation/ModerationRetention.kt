package it.pieper.moneylog.moderation

import it.pieper.moneylog.jooq.tables.references.ACTIVITY_LOG
import it.pieper.moneylog.jooq.tables.references.EMAIL_BLOCKS
import org.jooq.DSLContext
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Moderation's personal data is kept no longer than needed: the log for 180 days. */
@Component
class ModerationRetention(private val dsl: DSLContext) {
    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT24H")
    @Transactional
    fun run() {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        val cutoff = now.minusDays(KEPT_DAYS)
        dsl.deleteFrom(ACTIVITY_LOG).where(ACTIVITY_LOG.CREATED_AT.lt(cutoff)).execute()
        dsl.deleteFrom(EMAIL_BLOCKS).where(EMAIL_BLOCKS.EXPIRES_AT.lt(now)).execute()
    }

    private companion object {
        const val KEPT_DAYS = 180L
    }
}
