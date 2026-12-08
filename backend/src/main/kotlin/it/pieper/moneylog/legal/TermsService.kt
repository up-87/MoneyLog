package it.pieper.moneylog.legal

import it.pieper.loglib.peer.PeerTermsVersion
import it.pieper.moneylog.ENGLISH
import it.pieper.moneylog.auth.persistence.Role
import it.pieper.moneylog.jooq.tables.references.TERMS_ACCEPTANCES
import it.pieper.moneylog.jooq.tables.references.TERMS_TEXTS
import it.pieper.moneylog.jooq.tables.references.TERMS_VERSIONS
import it.pieper.moneylog.jooq.tables.references.USERS
import it.pieper.moneylog.languages
import it.pieper.moneylog.notifications.NotificationService
import it.pieper.loglib.federation.PeerTerms
import it.pieper.loglib.federation.PeerTermsOutbox
import it.pieper.loglib.federation.normalizedText
import it.pieper.moneylog.translations.TranslationFiles
import it.pieper.moneylog.translations.TranslationService
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/**
 * The published versions of the terms of service and who accepted which. A version is named by the
 * date it comes into force, from midnight of that day in the server's time zone, and holds its text
 * in each language as it was when published; a language can be added to it later, but no text
 * changes. The draft the administrator edits is the terms page of the translations.
 *
 * An account must accept the version in force before going on when that version asks for it, or
 * when it missed one that asked for it since the last version it accepted. The administrator is
 * never asked.
 */
@Service
class TermsService(
    private val dsl: DSLContext,
    private val translations: TranslationService,
    private val notifications: NotificationService,
    private val peer: PeerTermsOutbox,
) {
    /** Every published version, newest first. */
    @Transactional(readOnly = true)
    fun versions(): List<TermsVersion> {
        val languages = dsl.select(TERMS_TEXTS.VERSION, TERMS_TEXTS.LANGUAGE).from(TERMS_TEXTS).orderBy(TERMS_TEXTS.LANGUAGE)
            .fetchGroups(TERMS_TEXTS.VERSION, TERMS_TEXTS.LANGUAGE)
        return dsl.selectFrom(TERMS_VERSIONS).orderBy(TERMS_VERSIONS.VERSION.desc()).fetch { row ->
            TermsVersion(LocalDate.parse(row.version), row.mustAccept!!, row.publishedAt!!, row.announcedAt, languages[row.version].orEmpty().filterNotNull())
        }
    }

    /** The version in force on [today]: the newest whose date has come. */
    @Transactional(readOnly = true)
    fun inForce(today: LocalDate = LocalDate.now()): TermsVersion? = versions().inForce(today)

    /** The version that comes into force next after [today]. */
    @Transactional(readOnly = true)
    fun upcoming(today: LocalDate = LocalDate.now()): TermsVersion? = versions().upcoming(today)

    /** The text of [version] and its language: [language]'s, else the English one, else any; null for a version there is not. */
    @Transactional(readOnly = true)
    fun text(version: LocalDate, language: String): Pair<String, String>? {
        val texts = dsl.select(TERMS_TEXTS.LANGUAGE, TERMS_TEXTS.TEXT).from(TERMS_TEXTS)
            .where(TERMS_TEXTS.VERSION.eq(version.toString())).orderBy(TERMS_TEXTS.LANGUAGE)
            .fetch { it.value1()!! to it.value2()!! }.toMap()
        val chosen = listOf(language, ENGLISH).firstOrNull(texts::containsKey) ?: texts.keys.firstOrNull() ?: return null
        return texts.getValue(chosen) to chosen
    }

    /** The text of [version] in exactly [language]; null where it has none. */
    @Transactional(readOnly = true)
    fun textIn(version: LocalDate, language: String): String? =
        dsl.select(TERMS_TEXTS.TEXT).from(TERMS_TEXTS)
            .where(TERMS_TEXTS.VERSION.eq(version.toString()), TERMS_TEXTS.LANGUAGE.eq(language))
            .fetchOne(TERMS_TEXTS.TEXT)

    /** [version] with all its texts, as the sister app keeps it too. */
    @Transactional(readOnly = true)
    fun asPeerVersion(version: LocalDate): PeerTermsVersion {
        val row = dsl.selectFrom(TERMS_VERSIONS).where(TERMS_VERSIONS.VERSION.eq(version.toString())).fetchSingle()
        val texts = dsl.select(TERMS_TEXTS.LANGUAGE, TERMS_TEXTS.TEXT).from(TERMS_TEXTS)
            .where(TERMS_TEXTS.VERSION.eq(version.toString())).fetch { it.value1()!! to it.value2()!! }.toMap()
        return PeerTermsVersion(row.version!!, row.mustAccept!!, texts)
    }

    /** Every version with its texts, oldest first, for the sister app. */
    @Transactional(readOnly = true)
    fun asPeerVersions(): List<PeerTermsVersion> = versions().reversed().map { asPeerVersion(it.version) }

    /**
     * Publishes a version as the sister app published it, without telling it back. Null once it is
     * here; [ALREADY_THERE] when it was with the same texts; a reason when one of the same date has
     * other texts here, which stays.
     */
    @Transactional
    fun takeFromPeer(version: PeerTermsVersion): String? {
        val date = LocalDate.parse(version.version)
        if (dsl.fetchExists(TERMS_VERSIONS, TERMS_VERSIONS.VERSION.eq(version.version))) {
            val here = asPeerVersion(date).texts
            return if (version.texts.all { (language, text) -> here[language] == null || normalizedText(here.getValue(language)) == normalizedText(text) }) ALREADY_THERE else PeerTerms.TERMS_DIFFER
        }
        dsl.insertInto(TERMS_VERSIONS)
            .set(TERMS_VERSIONS.VERSION, version.version)
            .set(TERMS_VERSIONS.MUST_ACCEPT, version.mustAccept)
            .set(TERMS_VERSIONS.PUBLISHED_AT, now())
            .execute()
        version.texts.forEach { (language, text) -> insertText(date, language, text) }
        return null
    }

    /** A language the sister app added to a version; one this version has already keeps its text. */
    @Transactional
    fun takeLanguageFromPeer(version: LocalDate, language: String, text: String) {
        if (!dsl.fetchExists(TERMS_VERSIONS, TERMS_VERSIONS.VERSION.eq(version.toString()))) return
        if (dsl.fetchExists(TERMS_TEXTS, TERMS_TEXTS.VERSION.eq(version.toString()), TERMS_TEXTS.LANGUAGE.eq(language))) return
        insertText(version, language, text)
    }

    /** A version the sister app withdrew goes here too, telling those here who accepted it. */
    @Transactional
    fun takeWithdrawalFromPeer(version: LocalDate) {
        if (!dsl.fetchExists(TERMS_VERSIONS, TERMS_VERSIONS.VERSION.eq(version.toString()))) return
        notifications.termsWithdrawn(acceptors(version), version)
        dsl.deleteFrom(TERMS_VERSIONS).where(TERMS_VERSIONS.VERSION.eq(version.toString())).execute()
    }

    /** An account kept in both accepted [version] there; nothing for a version this app does not have. */
    @Transactional
    fun takeAcceptanceFromPeer(userId: UUID, version: LocalDate, language: String) {
        if (!dsl.fetchExists(TERMS_VERSIONS, TERMS_VERSIONS.VERSION.eq(version.toString()))) return
        insertAcceptance(userId, version, language)
    }

    /** The versions the account accepted, for the sister app. */
    @Transactional(readOnly = true)
    fun acceptedVersions(userId: UUID): List<String> = acceptedBy(userId).sorted().map(LocalDate::toString)

    /** How many accounts accepted each version; a version nobody accepted is missing. */
    @Transactional(readOnly = true)
    fun acceptanceCounts(): Map<LocalDate, Int> =
        dsl.select(TERMS_ACCEPTANCES.VERSION, DSL.count()).from(TERMS_ACCEPTANCES).groupBy(TERMS_ACCEPTANCES.VERSION)
            .fetch { LocalDate.parse(it.value1()) to it.value2() }.toMap()

    /** Notes that the accounts are told of [version] by email now, and returns it. */
    @Transactional
    fun markAnnounced(version: LocalDate): TermsVersion {
        val updated = dsl.update(TERMS_VERSIONS).set(TERMS_VERSIONS.ANNOUNCED_AT, now())
            .where(TERMS_VERSIONS.VERSION.eq(version.toString())).execute()
        require(updated == 1) { "There is no version $version of the terms." }
        return versions().single { it.version == version }
    }

    /**
     * Publishes the drafts as the version of [version], which comes into force that day: the terms
     * page of every language that has one of its own, and the English one; a language whose draft
     * is still the English one is left out, to be added once translated. A version to accept
     * counts as accepted by its publisher.
     */
    @Transactional
    fun publish(by: UUID, version: LocalDate, mustAccept: Boolean, today: LocalDate = LocalDate.now()): TermsVersion {
        require(version >= today) { "A new version of the terms cannot come into force in the past." }
        val newest = versions().firstOrNull()?.version
        require(newest == null || version > newest) { "A new version of the terms comes into force after the newest one, $newest." }
        dsl.insertInto(TERMS_VERSIONS)
            .set(TERMS_VERSIONS.VERSION, version.toString())
            .set(TERMS_VERSIONS.MUST_ACCEPT, mustAccept)
            .set(TERMS_VERSIONS.PUBLISHED_AT, now())
            .set(TERMS_VERSIONS.PUBLISHED_BY, by)
            .execute()
        languages().forEach { code -> draft(code)?.let { insertText(version, code, it) } }
        if (mustAccept) {
            val language = dsl.select(USERS.LANGUAGE).from(USERS).where(USERS.ID.eq(by)).fetchOne(USERS.LANGUAGE) ?: ENGLISH
            insertAcceptance(by, version, text(version, language)!!.second)
        }
        peer.published(asPeerVersion(version))
        return versions().single { it.version == version }
    }

    /**
     * Gives [version] its text in [language], from that language's draft; a language it has keeps
     * its text, and a draft that is still the English one is refused.
     */
    @Transactional
    fun addLanguage(version: LocalDate, language: String) {
        require(dsl.fetchExists(TERMS_VERSIONS, TERMS_VERSIONS.VERSION.eq(version.toString()))) { "There is no version $version of the terms." }
        require(!dsl.fetchExists(TERMS_TEXTS, TERMS_TEXTS.VERSION.eq(version.toString()), TERMS_TEXTS.LANGUAGE.eq(language))) {
            "This version of the terms has a text in this language already; it never changes."
        }
        val text = requireNotNull(translations.page(language, TERMS)) { "There are no terms in this language to add." }
        require(draft(language) != null) { "The terms in this language are still the English ones; translate them first." }
        insertText(version, language, text)
        peer.languageAdded(version, language, text)
    }

    /** The languages whose terms draft is their own: English, and each whose draft is not the English one. */
    @Transactional(readOnly = true)
    fun draftLanguages(): List<String> = languages().filter { draft(it) != null }

    /**
     * The terms draft of [language] to publish: null where there is none, or where it is still the
     * English one, as a new language's is until translated.
     */
    private fun draft(language: String): String? {
        val text = translations.page(language, TERMS) ?: return null
        return text.takeUnless { language != ENGLISH && it == translations.page(ENGLISH, TERMS) }
    }

    /**
     * Takes back [version] before it comes into force: each account that accepted it is told so,
     * then it goes with its texts and acceptances. Returns how many accounts were told.
     */
    @Transactional
    fun withdraw(version: LocalDate, today: LocalDate = LocalDate.now()): Int {
        require(version > today) { "Only a version of the terms that is not yet in force can be withdrawn." }
        require(dsl.fetchExists(TERMS_VERSIONS, TERMS_VERSIONS.VERSION.eq(version.toString()))) { "There is no version $version of the terms." }
        val accepted = acceptors(version)
        notifications.termsWithdrawn(accepted, version)
        dsl.deleteFrom(TERMS_VERSIONS).where(TERMS_VERSIONS.VERSION.eq(version.toString())).execute()
        peer.withdrawn(version)
        return accepted.size
    }

    /**
     * The account accepts [version], asked for in [language]; only the version in force or the one
     * coming next. It is noted with the language of the text it was shown, English where [version]
     * has none in [language].
     */
    @Transactional
    fun accept(userId: UUID, version: LocalDate, language: String, today: LocalDate = LocalDate.now()) {
        val versions = versions()
        require(version == versions.inForce(today)?.version || version == versions.upcoming(today)?.version) {
            "Only the terms in force or those coming next can be accepted."
        }
        val read = read(version, language)
        insertAcceptance(userId, version, read)
        peer.accepted(userId, version, read)
    }

    /** A new account accepts the version in force, asked for in [language]; nothing while there is none. */
    @Transactional
    fun acceptInForce(userId: UUID, language: String) {
        val version = inForce() ?: return
        insertAcceptance(userId, version.version, read(version.version, language))
    }

    /** The language of the text of [version] shown to whoever asks for it in [language]. */
    private fun read(version: LocalDate, language: String): String {
        require(TranslationFiles.LANGUAGE_CODE.matches(language)) { "A language code has two or three letters." }
        return text(version, language)?.second ?: language
    }

    /**
     * The account closed the notice of [version]: that covers it and every earlier version, and the
     * notice shows again for a later one. Closing an earlier one keeps the later date.
     */
    @Transactional
    fun dismissNotice(userId: UUID, version: LocalDate) {
        dsl.update(USERS).set(USERS.TERMS_NOTICE_DISMISSED, version.toString())
            .where(USERS.ID.eq(userId), USERS.TERMS_NOTICE_DISMISSED.isNull.or(USERS.TERMS_NOTICE_DISMISSED.lt(version.toString())))
            .execute()
    }

    /** Where the account stands with the terms on [today]. */
    @Transactional(readOnly = true)
    fun status(userId: UUID, today: LocalDate = LocalDate.now()): TermsStatus {
        val versions = versions()
        val user = dsl.select(USERS.ROLE, USERS.CREATED_AT, USERS.TERMS_NOTICE_DISMISSED).from(USERS).where(USERS.ID.eq(userId)).fetchSingle()
        val accepted = acceptedBy(userId)
        val inForce = versions.inForce(today)
        val upcoming = versions.upcoming(today)
        val mustAccept = mustAcceptNow(versions, accepted, user[USERS.CREATED_AT]!!.localDate(), user[USERS.ROLE] == Role.ADMIN, today)
        val dismissed = user[USERS.TERMS_NOTICE_DISMISSED]?.let(LocalDate::parse)
        // The next version first, else the one in force: one not accepted, nor closed with it or a later one.
        val notice = if (mustAccept) null else listOfNotNull(upcoming, inForce).firstOrNull { version ->
            version.version !in accepted && (dismissed == null || version.version > dismissed)
        }
        return TermsStatus(
            inForce = inForce,
            upcoming = upcoming,
            mustAcceptNow = mustAccept,
            acceptedInForce = inForce != null && inForce.version in accepted,
            acceptedUpcoming = upcoming != null && upcoming.version in accepted,
            notice = notice,
        )
    }

    /**
     * Whether the account must accept a version on [today] before going on, as [status] tells it;
     * never the administrator, nor an account there is not.
     */
    @Transactional(readOnly = true)
    fun mustAcceptNow(userId: UUID, today: LocalDate = LocalDate.now()): Boolean {
        val user = dsl.select(USERS.ROLE, USERS.CREATED_AT).from(USERS).where(USERS.ID.eq(userId)).fetchOne() ?: return false
        if (user[USERS.ROLE] == Role.ADMIN) return false
        return mustAcceptNow(versions(), acceptedBy(userId), user[USERS.CREATED_AT]!!.localDate(), admin = false, today = today)
    }

    /** Where every account stands with the terms on [today], with the newest version each accepted. */
    @Transactional(readOnly = true)
    fun accountStates(today: LocalDate = LocalDate.now()): Map<UUID, AccountTerms> {
        val versions = versions()
        val inForce = versions.inForce(today)
        val rows = dsl.select(USERS.ID, USERS.ROLE, USERS.CREATED_AT, TERMS_ACCEPTANCES.VERSION)
            .from(USERS)
            .leftJoin(TERMS_ACCEPTANCES).on(TERMS_ACCEPTANCES.USER_ID.eq(USERS.ID))
            .fetchGroups(USERS.ID)
        return rows.mapValues { (_, accounts) ->
            val first = accounts.first()
            val accepted = accounts.mapNotNull { it[TERMS_ACCEPTANCES.VERSION]?.let(LocalDate::parse) }.toSet()
            val admin = first[USERS.ROLE] == Role.ADMIN
            val state = when {
                admin || inForce == null || inForce.version in accepted -> AccountTermsState.CURRENT
                mustAcceptNow(versions, accepted, first[USERS.CREATED_AT]!!.localDate(), admin = false, today = today) -> AccountTermsState.REQUIRED
                else -> AccountTermsState.PENDING
            }
            AccountTerms(state, accepted.maxOrNull())
        }.mapKeys { it.key!! }
    }

    /**
     * Publishes the first version, of [FIRST_VERSION], when there is none yet: to accept, with the
     * terms MoneyLog brings in each of its languages. Accounts already there count as having accepted
     * it when they were created, in their language.
     */
    @EventListener(ApplicationReadyEvent::class)
    @Transactional
    fun seedIfEmpty() {
        if (dsl.fetchExists(TERMS_VERSIONS)) return
        dsl.insertInto(TERMS_VERSIONS)
            .set(TERMS_VERSIONS.VERSION, FIRST_VERSION.toString())
            .set(TERMS_VERSIONS.MUST_ACCEPT, true)
            .set(TERMS_VERSIONS.PUBLISHED_AT, now())
            .execute()
        TranslationFiles.bundled.keys.forEach { path ->
            val language = BUNDLED_TERMS.matchEntire(path)?.groupValues?.get(1) ?: return@forEach
            insertText(FIRST_VERSION, language, TranslationFiles.bundledBytes(path)!!.toString(Charsets.UTF_8))
        }
        dsl.insertInto(TERMS_ACCEPTANCES, TERMS_ACCEPTANCES.USER_ID, TERMS_ACCEPTANCES.VERSION, TERMS_ACCEPTANCES.ACCEPTED_AT, TERMS_ACCEPTANCES.LANGUAGE)
            .select(dsl.select(USERS.ID, DSL.inline(FIRST_VERSION.toString()), USERS.CREATED_AT, USERS.LANGUAGE).from(USERS))
            .execute()
        log.info("Published the first version of the terms of service: {}", FIRST_VERSION)
    }

    /** The accounts that accepted [version]. */
    private fun acceptors(version: LocalDate): List<UUID> =
        dsl.select(TERMS_ACCEPTANCES.USER_ID).from(TERMS_ACCEPTANCES)
            .where(TERMS_ACCEPTANCES.VERSION.eq(version.toString())).fetch(TERMS_ACCEPTANCES.USER_ID).filterNotNull()

    /** The versions the account accepted. */
    private fun acceptedBy(userId: UUID): Set<LocalDate> =
        dsl.select(TERMS_ACCEPTANCES.VERSION).from(TERMS_ACCEPTANCES).where(TERMS_ACCEPTANCES.USER_ID.eq(userId))
            .fetch { LocalDate.parse(it.value1()) }.toSet()

    private fun insertText(version: LocalDate, language: String, text: String) {
        dsl.insertInto(TERMS_TEXTS)
            .set(TERMS_TEXTS.VERSION, version.toString())
            .set(TERMS_TEXTS.LANGUAGE, language)
            .set(TERMS_TEXTS.TEXT, normalizedText(text))
            .execute()
    }

    private fun insertAcceptance(userId: UUID, version: LocalDate, language: String) {
        require(TranslationFiles.LANGUAGE_CODE.matches(language)) { "A language code has two or three letters." }
        dsl.insertInto(TERMS_ACCEPTANCES)
            .set(TERMS_ACCEPTANCES.USER_ID, userId)
            .set(TERMS_ACCEPTANCES.VERSION, version.toString())
            .set(TERMS_ACCEPTANCES.ACCEPTED_AT, now())
            .set(TERMS_ACCEPTANCES.LANGUAGE, language)
            .onConflictDoNothing()
            .execute()
    }

    private fun now() = OffsetDateTime.now(ZoneOffset.UTC)

    private fun OffsetDateTime.localDate(): LocalDate = atZoneSameInstant(ZoneId.systemDefault()).toLocalDate()

    companion object {
        /** The version MoneyLog starts with: the date of the terms it brings. */
        val FIRST_VERSION: LocalDate = LocalDate.of(2026, 10, 30)

        /** The answer of [takeFromPeer] for a version that was here already, as it is there. */
        const val ALREADY_THERE = "ALREADY_THERE"

        private const val TERMS = "terms"
        private val BUNDLED_TERMS = Regex("""^i18n/terms\.([a-z]{2,3})\.md$""")
        private val log = LoggerFactory.getLogger(TermsService::class.java)

        /** Of [this], newest first, the version in force on [today]. */
        private fun List<TermsVersion>.inForce(today: LocalDate) = firstOrNull { it.version <= today }

        /** Of [this], newest first, the version that comes into force next after [today]. */
        private fun List<TermsVersion>.upcoming(today: LocalDate) = lastOrNull { it.version > today }

        /**
         * Whether an account created on [created] that accepted [accepted] must accept a version on
         * [today] before going on: never the administrator, nor once it accepted the version in force.
         * Otherwise it must when that version asks for it, or when a version since the newest it
         * accepted asked for it, came into force by today, came after the account was created, and was
         * never accepted.
         */
        internal fun mustAcceptNow(versions: List<TermsVersion>, accepted: Set<LocalDate>, created: LocalDate, admin: Boolean, today: LocalDate): Boolean {
            if (admin) return false
            val inForce = versions.inForce(today) ?: return false
            if (inForce.version in accepted) return false
            if (inForce.mustAccept) return true
            val last = accepted.filter { it <= today }.maxOrNull()
            return versions.any { version ->
                version.mustAccept && (last == null || version.version > last) && version.version <= today &&
                    version.version >= created && version.version !in accepted
            }
        }
    }
}
