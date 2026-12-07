package it.pieper.moneylog.legal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.extensions.Extension
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.jooq.tables.references.NOTIFICATIONS
import it.pieper.moneylog.jooq.tables.references.TERMS_ACCEPTANCES
import it.pieper.moneylog.jooq.tables.references.TERMS_VERSIONS
import it.pieper.moneylog.jooq.tables.references.USERS
import it.pieper.moneylog.translations.TranslationService
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@SpringBootTest
@ActiveProfiles("test")
class TermsServiceSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var terms: TermsService
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var translations: TranslationService
    @Autowired private lateinit var dsl: DSLContext

    private val admin by lazy { users.adminId() }

    private val seed = LocalDate.of(2026, 10, 30)
    private val flagged = LocalDate.of(2026, 11, 1)
    private val unflagged = LocalDate.of(2026, 12, 1)

    /** A new account that came into being on [created] and has accepted nothing. */
    private fun account(created: LocalDate): UUID {
        val name = "terms${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val id = userStore.create(name, "$name@example.test", "tricycle-harbor-42").id
        dsl.deleteFrom(TERMS_ACCEPTANCES).where(TERMS_ACCEPTANCES.USER_ID.eq(id)).execute()
        dsl.update(USERS).set(USERS.CREATED_AT, created.atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime().plusHours(12))
            .where(USERS.ID.eq(id)).execute()
        return id
    }

    /** Versions A (to accept) of 2026-11-01 and B (not to accept) of 2026-12-01 after the seeded one. */
    private fun publishAandB() {
        terms.publish(admin, flagged, mustAccept = true, today = flagged.minusDays(1))
        terms.publish(admin, unflagged, mustAccept = false, today = flagged)
    }

    init {
        afterTest {
            // Only the seeded version stays, as MoneyLog starts with it.
            dsl.deleteFrom(TERMS_VERSIONS).where(TERMS_VERSIONS.VERSION.ne(seed.toString())).execute()
        }

        test("the seeded first version is in force and must be accepted") {
            val today = LocalDate.of(2026, 11, 26)
            val inForce = terms.inForce(today).shouldNotBeNull()
            inForce.version shouldBe seed
            inForce.mustAccept shouldBe true
            inForce.languages shouldContainAll listOf("en", "de")
            terms.text(seed, "en").shouldNotBeNull().let { (text, language) ->
                language shouldBe "en"
                text shouldContain "# Terms of Service"
            }
            terms.text(seed, "de").shouldNotBeNull().let { (text, language) ->
                language shouldBe "de"
                text shouldContain "# Nutzungsbedingungen"
            }
            terms.upcoming(today) shouldBe null

            val user = account(LocalDate.of(2026, 11, 20))
            terms.status(user, today).mustAcceptNow shouldBe true
            terms.status(admin, today).mustAcceptNow shouldBe false
            terms.accept(user, seed, "de", today)
            terms.status(user, today).let {
                it.mustAcceptNow shouldBe false
                it.acceptedInForce shouldBe true
                it.notice shouldBe null
            }
        }

        test("a flagged version in force must be accepted until accepted") {
            terms.publish(admin, flagged, mustAccept = true, today = flagged.minusDays(1))
            val user = account(LocalDate.of(2026, 10, 1))
            terms.accept(user, seed, "en", seed)
            val today = flagged.plusDays(1)
            terms.status(user, today).let {
                it.inForce?.version shouldBe flagged
                it.mustAcceptNow shouldBe true
                it.acceptedInForce shouldBe false
                it.notice shouldBe null
            }
            terms.status(admin, today).mustAcceptNow shouldBe false
            terms.accept(user, flagged, "en", today)
            terms.status(user, today).let {
                it.mustAcceptNow shouldBe false
                it.acceptedInForce shouldBe true
            }
        }

        test("an unflagged version in force needs no acceptance, only a notice") {
            terms.publish(admin, flagged, mustAccept = false, today = flagged.minusDays(1))
            val user = account(LocalDate.of(2026, 10, 1))
            terms.accept(user, seed, "en", seed)
            val today = flagged.plusDays(1)
            terms.status(user, today).let {
                it.mustAcceptNow shouldBe false
                it.acceptedInForce shouldBe false
                it.notice?.version shouldBe flagged
            }
            terms.dismissNotice(user, flagged)
            terms.status(user, today).notice shouldBe null
        }

        test("closing the notice of the next version covers the one in force until a newer one comes") {
            // V2 in force and not accepted, as it need not be; V3 to come.
            terms.publish(admin, flagged, mustAccept = false, today = flagged.minusDays(1))
            terms.publish(admin, unflagged, mustAccept = false, today = flagged)
            val user = account(LocalDate.of(2026, 10, 1))
            terms.accept(user, seed, "en", seed)
            val today = LocalDate.of(2026, 11, 15)
            terms.status(user, today).notice?.version shouldBe unflagged

            terms.dismissNotice(user, unflagged)
            terms.status(user, today).notice shouldBe null
            // Closing an earlier one afterwards does not bring the later one back.
            terms.dismissNotice(user, flagged)
            terms.status(user, today).notice shouldBe null
            terms.status(user, unflagged).notice shouldBe null

            val newer = LocalDate.of(2027, 1, 1)
            terms.publish(admin, newer, mustAccept = false, today = today)
            terms.status(user, unflagged.plusDays(1)).notice?.version shouldBe newer
        }

        test("an acceptance names the language of the text that was read") {
            val user = account(LocalDate.of(2026, 10, 1))
            terms.accept(user, seed, "fr", LocalDate.of(2026, 11, 26))
            dsl.select(TERMS_ACCEPTANCES.LANGUAGE).from(TERMS_ACCEPTANCES)
                .where(TERMS_ACCEPTANCES.USER_ID.eq(user), TERMS_ACCEPTANCES.VERSION.eq(seed.toString()))
                .fetchSingle(TERMS_ACCEPTANCES.LANGUAGE) shouldBe "en"
            val german = account(LocalDate.of(2026, 10, 1))
            terms.accept(german, seed, "de", LocalDate.of(2026, 11, 26))
            dsl.select(TERMS_ACCEPTANCES.LANGUAGE).from(TERMS_ACCEPTANCES)
                .where(TERMS_ACCEPTANCES.USER_ID.eq(german), TERMS_ACCEPTANCES.VERSION.eq(seed.toString()))
                .fetchSingle(TERMS_ACCEPTANCES.LANGUAGE) shouldBe "de"
        }

        test("a user who missed a flagged version must accept the unflagged one in force") {
            publishAandB()
            val today = LocalDate.of(2026, 12, 2)
            val missed = account(LocalDate.of(2026, 10, 1))
            terms.accept(missed, seed, "en", seed)
            terms.status(missed, today).mustAcceptNow shouldBe true
            terms.accept(missed, unflagged, "en", today)
            terms.status(missed, today).mustAcceptNow shouldBe false

            // Registered under A: there was nothing before to have missed.
            val registeredUnderA = account(LocalDate.of(2026, 11, 15))
            terms.accept(registeredUnderA, flagged, "en", LocalDate.of(2026, 11, 15))
            terms.status(registeredUnderA, today).let {
                it.mustAcceptNow shouldBe false
                it.notice?.version shouldBe unflagged
            }
            val acceptedNothing = account(LocalDate.of(2026, 11, 15))
            terms.status(acceptedNothing, today).mustAcceptNow shouldBe false
        }

        test("accepting an upcoming version does not accept the one in force") {
            publishAandB()
            val today = LocalDate.of(2026, 11, 15)
            val user = account(LocalDate.of(2026, 10, 1))
            terms.accept(user, seed, "en", seed)
            terms.upcoming(today)?.version shouldBe unflagged
            terms.accept(user, unflagged, "en", today)
            terms.status(user, today).let {
                it.inForce?.version shouldBe flagged
                it.upcoming?.version shouldBe unflagged
                it.acceptedUpcoming shouldBe true
                it.acceptedInForce shouldBe false
                it.mustAcceptNow shouldBe true
            }
            // Neither an old version nor one that is not there can be accepted.
            shouldThrow<IllegalArgumentException> { terms.accept(user, seed, "en", today) }
            shouldThrow<IllegalArgumentException> { terms.accept(user, LocalDate.of(2027, 3, 1), "en", today) }
        }

        test("withdrawing an upcoming version notifies those who accepted it") {
            val today = LocalDate.of(2026, 11, 26)
            val version = LocalDate.of(2027, 1, 1)
            terms.publish(admin, version, mustAccept = false, today = today)
            val first = account(LocalDate.of(2026, 10, 1))
            val second = account(LocalDate.of(2026, 10, 1))
            account(LocalDate.of(2026, 10, 1))
            terms.accept(first, version, "en", today)
            terms.accept(second, version, "de", today)

            terms.withdraw(version, today) shouldBe 2
            terms.versions().map { it.version } shouldBe listOf(seed)
            dsl.fetchCount(TERMS_ACCEPTANCES, TERMS_ACCEPTANCES.VERSION.eq("2027-01-01")) shouldBe 0
            val notices = dsl.selectFrom(NOTIFICATIONS).where(NOTIFICATIONS.TYPE.eq("TERMS_WITHDRAWN"), NOTIFICATIONS.SUBJECT.eq("2027-01-01")).fetch()
            notices.map { it.userId }.toSet() shouldBe setOf(first, second)

            shouldThrow<IllegalArgumentException> { terms.withdraw(seed, today) }
            terms.publish(admin, LocalDate.of(2026, 12, 1), mustAccept = false, today = today)
            shouldThrow<IllegalArgumentException> { terms.withdraw(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1)) }
        }

        test("a version's texts never change, but a language can be added once") {
            val today = LocalDate.of(2026, 11, 26)
            val code = "qq"
            terms.publish(admin, unflagged, mustAccept = false, today = today)
            val german = terms.text(unflagged, "de").shouldNotBeNull().first
            translations.write("i18n/terms.de.md", "# Geändert\n".toByteArray())
            try {
                terms.text(unflagged, "de")?.first shouldBe german
            } finally {
                translations.delete("i18n/terms.de.md")
            }
            shouldThrow<IllegalArgumentException> { terms.addLanguage(unflagged, "de") }

            terms.text(unflagged, code).shouldNotBeNull().second shouldBe "en"
            translations.create(code)
            try {
                // Its terms are the English ones until translated: neither published nor added.
                terms.draftLanguages() shouldNotContain code
                terms.publish(admin, unflagged.plusDays(1), mustAccept = false, today = today).languages shouldNotContain code
                shouldThrow<IllegalArgumentException> { terms.addLanguage(unflagged, code) }.message shouldContain "still the English ones"
                translations.write("i18n/terms.$code.md", "# Terms in qq\n".toByteArray())
                terms.draftLanguages() shouldContain code
                terms.addLanguage(unflagged, code)
                terms.text(unflagged, code).shouldNotBeNull().second shouldBe code
                shouldThrow<IllegalArgumentException> { terms.addLanguage(unflagged, code) }
                terms.versions().single { it.version == unflagged }.languages shouldContainAll listOf("en", "de", code)
            } finally {
                translations.deleteLanguage(code)
            }
        }

        test("publishing needs a date not in the past and after the newest") {
            val today = LocalDate.of(2026, 11, 26)
            shouldThrow<IllegalArgumentException> { terms.publish(admin, today.minusDays(1), mustAccept = false, today = today) }
            shouldThrow<IllegalArgumentException> { terms.publish(admin, seed, mustAccept = false, today = seed) }
            terms.publish(admin, today, mustAccept = false, today = today).version shouldBe today
            shouldThrow<IllegalArgumentException> { terms.publish(admin, today, mustAccept = false, today = today) }
            val published = terms.publish(admin, unflagged, mustAccept = true, today = today)
            published.languages shouldContainAll listOf("en", "de")
            shouldThrow<IllegalArgumentException> { terms.publish(admin, unflagged.minusDays(1), mustAccept = false, today = today) }
            terms.versions().map { it.version } shouldBe listOf(unflagged, today, seed)
            // The publisher accepts a version to accept.
            terms.status(admin, unflagged).acceptedInForce shouldBe true
        }

        test("names each account's state") {
            publishAandB()
            val today = LocalDate.of(2026, 12, 2)
            val current = account(LocalDate.of(2026, 10, 1))
            terms.accept(current, seed, "en", seed)
            terms.accept(current, unflagged, "en", today)
            val pending = account(LocalDate.of(2026, 11, 15))
            terms.accept(pending, flagged, "en", LocalDate.of(2026, 11, 15))
            val required = account(LocalDate.of(2026, 10, 1))
            terms.accept(required, seed, "en", seed)

            val states = terms.accountStates(today)
            states[current] shouldBe AccountTerms(AccountTermsState.CURRENT, unflagged)
            states[pending] shouldBe AccountTerms(AccountTermsState.PENDING, flagged)
            states[required] shouldBe AccountTerms(AccountTermsState.REQUIRED, seed)
            states[admin]?.state shouldBe AccountTermsState.CURRENT
        }

        test("a version becomes active at midnight of its date in the server's time zone") {
            terms.publish(admin, unflagged, mustAccept = false, today = LocalDate.of(2026, 11, 26))
            terms.inForce(unflagged)?.version shouldBe unflagged
            terms.inForce(unflagged.minusDays(1))?.version shouldBe seed
            terms.upcoming(unflagged.minusDays(1))?.version shouldBe unflagged
            terms.upcoming(unflagged) shouldBe null
        }
    }
}
