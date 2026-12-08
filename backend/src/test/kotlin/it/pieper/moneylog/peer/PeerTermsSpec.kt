package it.pieper.moneylog.peer

import it.pieper.loglib.federation.AccountLinks
import it.pieper.loglib.federation.AccountSync
import it.pieper.loglib.federation.PeerDelivery
import it.pieper.loglib.federation.PeerTerms
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import it.pieper.loglib.peer.AccountFields
import it.pieper.loglib.peer.PeerEvent
import it.pieper.loglib.peer.PeerEventType
import it.pieper.loglib.peer.PeerTermsVersion
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.User
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.jooq.tables.references.ACTIVITY_LOG
import it.pieper.moneylog.jooq.tables.references.PEER_INBOX
import it.pieper.moneylog.jooq.tables.references.TERMS_ACCEPTANCES
import it.pieper.moneylog.jooq.tables.references.TERMS_VERSIONS
import it.pieper.moneylog.legal.TermsService
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.ObjectMapper
import java.time.LocalDate
import java.util.UUID

@PeerTest
class PeerTermsSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var terms: TermsService
    @Autowired private lateinit var peerTerms: PeerTerms
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var accountSync: AccountSync
    @Autowired private lateinit var links: AccountLinks
    @Autowired private lateinit var delivery: PeerDelivery
    @Autowired private lateinit var members: FakeMembers
    private val peer get() = members.mediaLog
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var json: ObjectMapper

    private val admin by lazy { users.adminId() }
    private val seed = LocalDate.of(2026, 10, 30)
    private val later = LocalDate.of(2031, 3, 1)

    private fun name() = "t" + UUID.randomUUID().toString().replace("-", "").take(12)

    private fun linkedUser(): User {
        val name = name()
        val user = userStore.create(name, "$name@example.test", "correct horse battery staple").also { users.markEmailVerified(it.id) }
        accountSync.emailConfirmed(user.id)
        delivery.deliver()
        members.all().forEach { it.delivered.clear() }
        return users.findById(user.id)!!
    }

    private fun sent(type: PeerEventType): List<PeerEvent> {
        delivery.deliver()
        return peer.delivered.filter { it.type == type.name }
    }

    private var seq = 0L

    private fun receive(type: PeerEventType, account: UUID, data: Any): String {
        if (seq == 0L) dsl.deleteFrom(PEER_INBOX).execute()
        val body = json.writeValueAsString(
            mapOf("epoch" to EPOCH, "events" to listOf(mapOf("seq" to ++seq, "type" to type.name, "accountId" to account, "data" to data))),
        )
        return mockMvc.perform(post("/peer/events").contentType(MediaType.APPLICATION_JSON).content(body).fromPeer("POST", "/peer/events", body))
            .andExpect(status().isOk).andReturn().response.contentAsString
    }

    private fun versions() = dsl.select(TERMS_VERSIONS.VERSION).from(TERMS_VERSIONS).fetch(TERMS_VERSIONS.VERSION).filterNotNull()

    init {
        beforeTest {
            members.reset()
            // What the sister app has is kept a minute; each test asks it anew.
            peerTerms.forget()
        }
        afterTest { dsl.deleteFrom(TERMS_VERSIONS).where(TERMS_VERSIONS.VERSION.gt(seed.toString())).execute() }

        test("a version published here goes there with its texts, and one withdrawn here goes there too") {
            terms.publish(admin, later, mustAccept = true, today = later.minusDays(1))
            val published = sent(PeerEventType.TERMS_PUBLISHED).single()
            published.data.path("version").asString() shouldBe later.toString()
            published.data.path("mustAccept").asBoolean() shouldBe true
            published.data.path("texts").path("de").asString() shouldContain "{services}"

            terms.withdraw(later, today = later.minusDays(1))
            sent(PeerEventType.TERMS_WITHDRAWN).single().data.path("version").asString() shouldBe later.toString()
        }

        test("a version published there is published here, once, and one with another text under its date is a clash") {
            val texts = mapOf("de" to "# Nutzungsbedingungen\n\nNeu für {services}.", "en" to "# Terms\n\nNew for {services}.")
            val data = mapOf("version" to later.toString(), "mustAccept" to true, "texts" to texts)
            receive(PeerEventType.TERMS_PUBLISHED, admin, data) shouldContain "APPLIED"
            versions() shouldContain later.toString()
            terms.textIn(later, "de") shouldBe texts["de"]
            // Nobody here published it, so nobody here accepted it yet.
            dsl.fetchCount(TERMS_ACCEPTANCES, TERMS_ACCEPTANCES.VERSION.eq(later.toString())) shouldBe 0
            // Nothing goes back.
            sent(PeerEventType.TERMS_PUBLISHED).size shouldBe 0

            receive(PeerEventType.TERMS_PUBLISHED, admin, data) shouldContain "SKIPPED"
            // The same text from a checkout on Windows is the same version.
            receive(PeerEventType.TERMS_PUBLISHED, admin, data + ("texts" to texts.mapValues { it.value.replace("\n", "\r\n") })) shouldContain "SKIPPED"
            receive(PeerEventType.TERMS_PUBLISHED, admin, data + ("texts" to mapOf("de" to "Anders."))) shouldContain
                """"status":"REJECTED","reason":"TERMS_DIFFER""""
            dsl.fetchExists(ACTIVITY_LOG, ACTIVITY_LOG.ACTION.eq("PEER_CONFLICT"), ACTIVITY_LOG.DETAIL.eq("TERMS_DIFFER")) shouldBe true

            receive(PeerEventType.TERMS_LANGUAGE_ADDED, admin, mapOf("version" to later.toString(), "language" to "fr", "text" to "# Conditions\r\n\r\nPour {services}."))
            terms.textIn(later, "fr") shouldBe "# Conditions\n\nPour {services}."

            receive(PeerEventType.TERMS_WITHDRAWN, admin, mapOf("version" to later.toString())) shouldContain "APPLIED"
            versions() shouldNotContain later.toString()
        }

        test("whoever accepts with an account kept in every member has accepted in all") {
            val user = linkedUser()
            terms.publish(admin, later, mustAccept = true, today = later.minusDays(1))
            terms.accept(user.id, later, "de", today = later.minusDays(1))
            sent(PeerEventType.TERMS_ACCEPTED).single { it.accountId == user.id }.data.path("version").asString() shouldBe later.toString()
            members.placeLog.delivered.single { it.type == PeerEventType.TERMS_ACCEPTED.name && it.accountId == user.id }

            val other = linkedUser()
            receive(PeerEventType.TERMS_ACCEPTED, other.id, mapOf("version" to later.toString(), "language" to "en"))
            dsl.fetchExists(TERMS_ACCEPTANCES, TERMS_ACCEPTANCES.USER_ID.eq(other.id), TERMS_ACCEPTANCES.VERSION.eq(later.toString())) shouldBe true
        }

        test("an account made there brings what it accepted there") {
            terms.publish(admin, later, mustAccept = false, today = later.minusDays(1))
            val account = UUID.randomUUID()
            val name = name()
            receive(
                PeerEventType.ACCOUNT_CREATED, account,
                mapOf(
                    "fields" to mapOf("username" to name, "email" to "$name@example.test", "passwordHash" to "{noop}x", "language" to "en", "gender" to "UNSPECIFIED"),
                    "versions" to AccountFields.ALL.associateWith { 1 },
                    "acceptedTerms" to listOf(seed.toString(), later.toString(), "2030-01-01"),
                ),
            ) shouldContain "APPLIED"
            dsl.select(TERMS_ACCEPTANCES.VERSION).from(TERMS_ACCEPTANCES).where(TERMS_ACCEPTANCES.USER_ID.eq(account))
                .fetch(TERMS_ACCEPTANCES.VERSION).toSet() shouldBe setOf(seed.toString(), later.toString())
        }

        test("the versions missing here are taken from the sister app's list") {
            peer.termsList = listOf(PeerTermsVersion(later.toString(), false, mapOf("en" to "# Terms\r\n\r\nFrom there.")))
            peerTerms.reconcile()
            versions() shouldContain later.toString()
            // Kept with line feeds only, as every member keeps it.
            terms.textIn(later, "en") shouldBe "# Terms\n\nFrom there."
        }

        test("one tick is enough while every member has the same version in force") {
            val same = terms.versions().map { version ->
                PeerTermsVersion(version.version.toString(), version.mustAccept, version.languages.associateWith { terms.textIn(version.version, it)!! })
            }
            peer.termsList = same
            peerTerms.forget()
            mockMvc.perform(get("/public/peer")).andReturn().response.contentAsString shouldContain "\"sharedTerms\":false"
            // PlaceLog has them from a checkout on Windows: still the same.
            members.placeLog.termsList = same.map { version -> version.copy(texts = version.texts.mapValues { it.value.replace("\n", "\r\n") }) }
            peerTerms.forget()
            mockMvc.perform(get("/public/peer")).andReturn().response.contentAsString shouldContain "\"sharedTerms\":true"
            peer.termsList = listOf(PeerTermsVersion(seed.toString(), true, mapOf("en" to "Other terms.")))
            peerTerms.forget()
            mockMvc.perform(get("/public/peer")).andReturn().response.contentAsString shouldContain "\"sharedTerms\":false"
        }
    }

    private companion object {
        val EPOCH: UUID = UUID.randomUUID()
    }
}
