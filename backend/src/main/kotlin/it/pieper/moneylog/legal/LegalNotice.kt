package it.pieper.moneylog.legal

import it.pieper.moneylog.settings.InstallationSettings
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.security.userId
import it.pieper.moneylog.jooq.tables.references.LEGAL_NOTICE
import org.jooq.DSLContext
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/**
 * Who runs this installation, as the legal notice and the privacy policy name them. [address] has
 * one line each for street, town and country; [hostingProvider] and [mailProvider] name a company
 * with its address. Empty until config/moneylog.yml or the administrator fills it in.
 */
data class LegalNotice(
    val operatorName: String = "",
    val address: String = "",
    val contactEmail: String = "",
    val hostingProvider: String = "",
    val mailProvider: String = "",
)

/** The legal notice as the administrator edits it, with whether it is complete. */
data class LegalNoticeResponse(
    val notice: LegalNotice,
    val complete: Boolean,
)

/**
 * The legal notice for everyone. The contact address comes in two parts, before and after the @, so
 * harvesters looking for addresses do not find it; the page puts it together in the browser.
 */
data class PublicLegalNotice(
    val operatorName: String,
    val address: String,
    /** The part before the @ and the part after it; empty while there is no address. */
    val contact: List<String>,
    val hostingProvider: String,
    val mailProvider: String,
)

/** What the installation still lacks, shown to the administrator and the moderators: the legal notice and sending emails. */
data class InstallationStatus(
    val legalNoticeComplete: Boolean,
    val mailEnabled: Boolean,
)

/**
 * The legal notice from config/moneylog.yml. Like sending emails, it counts until
 * the administrator saves the legal notice in the settings; afterwards the settings count.
 */
@ConfigurationProperties("moneylog.legal-notice")
data class LegalNoticeProperties(
    val operatorName: String = "",
    val address: String = "",
    val contactEmail: String = "",
    val hostingProvider: String = "",
    val mailProvider: String = "",
)

@Service
@EnableConfigurationProperties(LegalNoticeProperties::class)
class LegalNoticeService(
    private val dsl: DSLContext,
    private val users: UserStore,
    private val settings: InstallationSettings,
    private val configured: LegalNoticeProperties,
) {
    @Transactional(readOnly = true)
    fun notice(): LegalNoticeResponse {
        val notice = dsl.selectFrom(LEGAL_NOTICE).fetchOne()?.let {
            LegalNotice(it.operatorName, it.address, it.contactEmail, it.hostingProvider, it.mailProvider)
        } ?: with(configured) {
            LegalNotice(
                operatorName.trim(),
                address.lines().map(String::trim).filter(String::isNotEmpty).joinToString("\n"),
                contactEmail.trim(),
                hostingProvider.trim(),
                mailProvider.trim(),
            )
        }
        return LegalNoticeResponse(notice, complete(notice))
    }

    @Transactional(readOnly = true)
    fun publicNotice(): PublicLegalNotice {
        val notice = notice().notice
        return PublicLegalNotice(
            notice.operatorName,
            notice.address,
            notice.contactEmail.takeIf { '@' in it }?.split('@', limit = 2).orEmpty(),
            notice.hostingProvider,
            notice.mailProvider,
        )
    }

    /** The legal notice as the administrator edits it. */
    @Transactional(readOnly = true)
    fun notice(actorId: UUID): LegalNoticeResponse {
        users.requireAdmin(actorId)
        return notice()
    }

    /** Only the administrator changes the legal notice. */
    @Transactional
    fun update(actorId: UUID, notice: LegalNotice): LegalNoticeResponse {
        users.requireAdmin(actorId)
        val trimmed = validated(notice)
        store(trimmed)
        return LegalNoticeResponse(trimmed, complete(trimmed))
    }

    /** The notice without stray spaces and empty address lines; fails for what does not fit. */
    private fun validated(notice: LegalNotice): LegalNotice {
        val trimmed = LegalNotice(
            notice.operatorName.trim(),
            notice.address.lines().map(String::trim).filter(String::isNotEmpty).joinToString("\n"),
            notice.contactEmail.trim(),
            notice.hostingProvider.trim(),
            notice.mailProvider.trim(),
        )
        check(trimmed.operatorName.length <= 200, "A name has at most 200 characters.")
        check(trimmed.address.length <= 500 && trimmed.hostingProvider.length <= 500 && trimmed.mailProvider.length <= 500,
            "An address has at most 500 characters.")
        check(trimmed.contactEmail.isEmpty() || (trimmed.contactEmail.length <= 255 && EMAIL.matches(trimmed.contactEmail)),
            "Email must be valid.")
        return trimmed
    }

    private fun store(notice: LegalNotice) {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        dsl.insertInto(LEGAL_NOTICE)
            .set(LEGAL_NOTICE.ID, 1)
            .set(LEGAL_NOTICE.OPERATOR_NAME, notice.operatorName)
            .set(LEGAL_NOTICE.ADDRESS, notice.address)
            .set(LEGAL_NOTICE.CONTACT_EMAIL, notice.contactEmail)
            .set(LEGAL_NOTICE.HOSTING_PROVIDER, notice.hostingProvider)
            .set(LEGAL_NOTICE.MAIL_PROVIDER, notice.mailProvider)
            .set(LEGAL_NOTICE.UPDATED_AT, now)
            .onConflict(LEGAL_NOTICE.ID).doUpdate()
            .set(LEGAL_NOTICE.OPERATOR_NAME, notice.operatorName)
            .set(LEGAL_NOTICE.ADDRESS, notice.address)
            .set(LEGAL_NOTICE.CONTACT_EMAIL, notice.contactEmail)
            .set(LEGAL_NOTICE.HOSTING_PROVIDER, notice.hostingProvider)
            .set(LEGAL_NOTICE.MAIL_PROVIDER, notice.mailProvider)
            .set(LEGAL_NOTICE.UPDATED_AT, now)
            .execute()
    }

    @Transactional(readOnly = true)
    fun status(actorId: UUID): InstallationStatus {
        users.requireStaff(actorId)
        return InstallationStatus(notice().complete, settings.mail().enabled)
    }

    /** Everything the legal notice needs; who sends the emails only matters while MoneyLog sends them. */
    private fun complete(notice: LegalNotice) =
        listOf(notice.operatorName, notice.address, notice.contactEmail, notice.hostingProvider).all(String::isNotBlank) &&
            (!settings.mail().enabled || notice.mailProvider.isNotBlank())

    private fun check(valid: Boolean, message: String) {
        if (!valid) throw ResponseStatusException(HttpStatus.BAD_REQUEST, message)
    }

    private companion object {
        val EMAIL = Regex("\\A[^\\s@]{1,64}@[^\\s@.]+(?:\\.[^\\s@.]+)+\\z")
    }
}

@RestController
class LegalNoticeController(private val legal: LegalNoticeService) {
    /** What the legal notice and the privacy policy say about who runs MoneyLog. */
    @GetMapping("/public/legal-notice")
    fun notice(): PublicLegalNotice = legal.publicNotice()

    @GetMapping("/api/admin/legal-notice")
    fun noticeForEditing(@AuthenticationPrincipal jwt: Jwt): LegalNoticeResponse = legal.notice(jwt.userId())

    @PutMapping("/api/admin/legal-notice")
    fun update(@AuthenticationPrincipal jwt: Jwt, @RequestBody notice: LegalNotice): LegalNoticeResponse =
        legal.update(jwt.userId(), notice)

    /** For the administrator and the moderators on the start page: what the installation still lacks. */
    @GetMapping("/api/admin/installation")
    fun status(@AuthenticationPrincipal jwt: Jwt): InstallationStatus = legal.status(jwt.userId())
}
