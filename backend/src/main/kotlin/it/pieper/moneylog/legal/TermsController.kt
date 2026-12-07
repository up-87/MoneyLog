package it.pieper.moneylog.legal

import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.security.userId
import it.pieper.moneylog.config.userMessage
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.format.annotation.DateTimeFormat.ISO
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * The terms of service: every version and its texts for everyone, where an account stands with them
 * and its acceptance, and publishing, withdrawing and announcing versions for the administrator.
 */
@RestController
class TermsController(private val terms: TermsService, private val mail: TermsMail, private val users: UserStore) {
    /** Every published version, newest first. */
    @GetMapping("/public/terms")
    fun versions(): List<TermsVersion> = terms.versions()

    /** The text of a version in [language], else in English; 404 for a version there is not. */
    @GetMapping("/public/terms/{version}/{language}")
    fun text(@PathVariable @DateTimeFormat(iso = ISO.DATE) version: LocalDate, @PathVariable language: String): ResponseEntity<TermsText> {
        val (text, shown) = terms.text(version, language) ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok(TermsText(version, shown, text))
    }

    @GetMapping("/api/terms/status")
    fun status(@AuthenticationPrincipal jwt: Jwt): TermsStatus = terms.status(jwt.userId())

    /** The account accepts the version in force or the one coming next, read in the language it names. */
    @PostMapping("/api/terms/{version}/accept")
    fun accept(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable @DateTimeFormat(iso = ISO.DATE) version: LocalDate,
        @RequestBody request: AcceptTermsRequest,
    ): TermsStatus {
        terms.accept(jwt.userId(), version, request.language)
        return terms.status(jwt.userId())
    }

    /** The account closes the notice of a version it need not accept. */
    @PostMapping("/api/terms/{version}/dismiss")
    fun dismiss(@AuthenticationPrincipal jwt: Jwt, @PathVariable @DateTimeFormat(iso = ISO.DATE) version: LocalDate): TermsStatus {
        terms.dismissNotice(jwt.userId(), version)
        return terms.status(jwt.userId())
    }

    /**
     * Every version with how many accepted it, the server's time and zone, in which versions come
     * into force, and the languages whose terms draft can be published or added to a version.
     */
    @GetMapping("/api/admin/terms")
    fun admin(@AuthenticationPrincipal jwt: Jwt): AdminTerms {
        users.requireAdmin(jwt.userId())
        val counts = terms.acceptanceCounts()
        val zone = ZoneId.systemDefault()
        return AdminTerms(
            OffsetDateTime.now(zone),
            zone.id,
            terms.versions().map {
                AdminTermsVersion(it.version, it.mustAccept, it.publishedAt, it.announcedAt, it.languages, counts[it.version] ?: 0)
            },
            terms.draftLanguages(),
        )
    }

    /** The text of a version in exactly [language], to read; 404 where it has none. */
    @GetMapping("/api/admin/terms/{version}/{language}")
    fun adminText(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable @DateTimeFormat(iso = ISO.DATE) version: LocalDate,
        @PathVariable language: String,
    ): ResponseEntity<TermsText> {
        users.requireAdmin(jwt.userId())
        val text = terms.textIn(version, language) ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok(TermsText(version, language, text))
    }

    /** Publishes the drafts as a new version. */
    @PostMapping("/api/admin/terms")
    fun publish(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: PublishTermsRequest): TermsVersion {
        val admin = users.requireAdmin(jwt.userId())
        return terms.publish(admin.id, request.version, request.mustAccept)
    }

    /** Withdraws a version not yet in force; the accounts that accepted it are told. */
    @DeleteMapping("/api/admin/terms/{version}")
    fun withdraw(@AuthenticationPrincipal jwt: Jwt, @PathVariable @DateTimeFormat(iso = ISO.DATE) version: LocalDate): TermsWithdrawn {
        users.requireAdmin(jwt.userId())
        return TermsWithdrawn(terms.withdraw(version))
    }

    /** Gives a version its text in another language, from that language's draft. */
    @PostMapping("/api/admin/terms/{version}/languages/{language}")
    fun addLanguage(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable @DateTimeFormat(iso = ISO.DATE) version: LocalDate,
        @PathVariable language: String,
    ): TermsVersion {
        users.requireAdmin(jwt.userId())
        terms.addLanguage(version, language)
        return terms.versions().single { it.version == version }
    }

    /** Emails every account with a confirmed address about a version. */
    @PostMapping("/api/admin/terms/{version}/announce")
    fun announce(@AuthenticationPrincipal jwt: Jwt, @PathVariable @DateTimeFormat(iso = ISO.DATE) version: LocalDate): TermsAnnounced {
        users.requireAdmin(jwt.userId())
        return TermsAnnounced(mail.announce(version))
    }

    @ExceptionHandler(IllegalArgumentException::class)
    fun invalid(exception: IllegalArgumentException) =
        ResponseEntity.status(HttpStatus.BAD_REQUEST).body(mapOf("error" to (exception.userMessage() ?: "Invalid request.")))
}
