package it.pieper.moneylog.legal

import java.time.LocalDate
import java.time.OffsetDateTime

/**
 * A published version of the terms of service, named by the date it comes into force, with the
 * languages it has a text in. [mustAccept] asks every account to accept it before going on.
 */
data class TermsVersion(
    val version: LocalDate,
    val mustAccept: Boolean,
    val publishedAt: OffsetDateTime,
    val announcedAt: OffsetDateTime?,
    val languages: List<String>,
)

/**
 * Where an account stands with the terms: the version in force and the one coming next, whether it
 * must accept one before going on, which of the two it accepted, and the version a notice tells it
 * of: one it has not accepted, as it need not, and has not closed the notice of, nor of a later one.
 */
data class TermsStatus(
    val inForce: TermsVersion?,
    val upcoming: TermsVersion?,
    val mustAcceptNow: Boolean,
    val acceptedInForce: Boolean,
    val acceptedUpcoming: Boolean,
    val notice: TermsVersion?,
)

/** Where an account stands with the terms, for the list of accounts, with the newest version it accepted. */
data class AccountTerms(val state: AccountTermsState, val lastAccepted: LocalDate?)

enum class AccountTermsState {
    /** Accepted the version in force, or there is none. */
    CURRENT,

    /** Did not accept the version in force, and need not. */
    PENDING,

    /** Must accept a version before going on. */
    REQUIRED,
}

/** A version's text in a language, for reading it. */
data class TermsText(val version: LocalDate, val language: String, val text: String)

/** The language an account read the terms in when accepting them. */
data class AcceptTermsRequest(val language: String)

/** A new version for the administrator to publish from the drafts. */
data class PublishTermsRequest(val version: LocalDate, val mustAccept: Boolean)

/** How many accounts were told that the version they accepted was withdrawn. */
data class TermsWithdrawn(val notified: Int)

/** How many accounts are emailed about a version. */
data class TermsAnnounced(val recipients: Int)

/**
 * The versions for the administrator, with the time and zone of the server, in which a version comes
 * into force at midnight, and the languages whose terms draft is their own, not still the English one.
 */
data class AdminTerms(val serverTime: OffsetDateTime, val zone: String, val versions: List<AdminTermsVersion>, val draftLanguages: List<String>)

/** A version for the administrator, with how many accounts accepted it. */
data class AdminTermsVersion(
    val version: LocalDate,
    val mustAccept: Boolean,
    val publishedAt: OffsetDateTime,
    val announcedAt: OffsetDateTime?,
    val languages: List<String>,
    val accepted: Int,
)
