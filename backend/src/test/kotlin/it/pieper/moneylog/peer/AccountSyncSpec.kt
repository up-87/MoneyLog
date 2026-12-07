package it.pieper.moneylog.peer

import it.pieper.loglib.federation.AccountLinks
import it.pieper.loglib.federation.AccountSync
import it.pieper.loglib.federation.PeerDelivery
import it.pieper.loglib.federation.LinkStatus
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import it.pieper.loglib.peer.AccountFields
import it.pieper.loglib.peer.EventResult
import it.pieper.loglib.peer.PeerEvent
import it.pieper.loglib.peer.PeerEventType
import it.pieper.loglib.peer.ResultStatus
import it.pieper.moneylog.Gender
import it.pieper.moneylog.auth.api.UpdateProfileRequest
import it.pieper.moneylog.auth.application.EmailVerificationService
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.User
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.jooq.tables.references.PEER_INBOX
import it.pieper.moneylog.jooq.tables.references.PEER_OUTBOX
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.ObjectMapper
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@PeerTest
class AccountSyncSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var emailVerification: EmailVerificationService
    @Autowired private lateinit var accountSync: AccountSync
    @Autowired private lateinit var links: AccountLinks
    @Autowired private lateinit var delivery: PeerDelivery
    @Autowired private lateinit var members: FakeMembers
    private val peer get() = members.mediaLog
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var passwordEncoder: PasswordEncoder
    @Autowired private lateinit var json: ObjectMapper
    @Autowired private lateinit var transaction: TransactionTemplate

    private val password = "correct horse battery staple"

    private fun name() = "s" + UUID.randomUUID().toString().replace("-", "").take(12)

    /** A confirmed account kept in every member, as it is once they took it. */
    private fun linkedUser(): User {
        val name = name()
        val user = userStore.create(name, "$name@example.test", password).also { users.markEmailVerified(it.id) }
        accountSync.emailConfirmed(user.id)
        delivery.deliver()
        links.find(user.id, "MediaLog")!!.status shouldBe LinkStatus.ACTIVE
        members.all().forEach { it.delivered.clear() }
        return users.findById(user.id)!!
    }

    private fun sent(type: PeerEventType, account: UUID): List<PeerEvent> {
        delivery.deliver()
        return peer.delivered.filter { it.type == type.name && it.accountId == account }
    }

    private var seq = 0L

    private fun receive(type: PeerEventType, account: UUID, data: Any, from: String = PEER_TEST_SENDER): String {
        if (seq == 0L) dsl.deleteFrom(PEER_INBOX).execute()
        val body = json.writeValueAsString(
            mapOf("epoch" to EPOCH, "events" to listOf(mapOf("seq" to ++seq, "type" to type.name, "accountId" to account, "data" to data))),
        )
        return mockMvc.perform(
            post("/peer/events").contentType(MediaType.APPLICATION_JSON).content(body).fromPeer("POST", "/peer/events", body, from = from),
        ).andExpect(status().isOk).andReturn().response.contentAsString
    }

    private fun created(
        account: UUID,
        name: String,
        email: String = "$name@example.test",
        hash: String = passwordEncoder.encode(password)!!,
        from: String = PEER_TEST_SENDER,
    ) =
        receive(
            PeerEventType.ACCOUNT_CREATED, account,
            mapOf(
                "fields" to mapOf(
                    "username" to name, "email" to email, "passwordHash" to hash, "language" to "de",
                    "birthDate" to "1990-05-04", "gender" to "FEMALE", "country" to "DE",
                ),
                "versions" to ALL_FIELDS.associateWith { 1 },
            ),
            from,
        )

    init {
        beforeTest { members.reset() }

        test("every registration makes the account in every member once the address is confirmed, with the password as a hash") {
            val name = name()
            val pending = userStore.register(name, "$name@example.test", password, null, acceptedTerms = true)
            val user = users.findByUsernameIgnoreCase(name)!!
            links.all(user.id) shouldBe emptyList()
            sent(PeerEventType.ACCOUNT_CREATED, user.id).size shouldBe 0

            emailVerification.confirm(name, pending.code.shouldNotBeNull()).shouldNotBeNull()
            val event = sent(PeerEventType.ACCOUNT_CREATED, user.id).single()
            val data = event.data.toString()
            event.data.path("fields").path("passwordHash").asString() shouldStartWith "{bcrypt}"
            data shouldNotContain password
            event.data.path("fields").path("username").asString() shouldBe name
            members.placeLog.delivered.single { it.type == PeerEventType.ACCOUNT_CREATED.name && it.accountId == user.id }
            links.all(user.id).map { it.member to it.status } shouldBe listOf("MediaLog" to LinkStatus.ACTIVE, "PlaceLog" to LinkStatus.ACTIVE)
        }

        test("an account made there is made here with the same id, confirmed, signing in with the password from there") {
            val account = UUID.randomUUID()
            val name = name()
            created(account, name) shouldContain "\"status\":\"APPLIED\""
            val user = users.findById(account).shouldNotBeNull()
            user.username shouldBe name
            user.emailVerified shouldBe true
            user.language shouldBe "de"
            user.birthDate shouldBe LocalDate.of(1990, 5, 4)
            user.gender shouldBe Gender.FEMALE
            userStore.authenticate(name, password)?.id shouldBe account
            links.find(account, "MediaLog")!!.let {
                it.status shouldBe LinkStatus.ACTIVE
                it.createdHere shouldBe false
            }
            // Again, e.g. after a lost answer: nothing changes.
            created(account, name) shouldContain "\"status\":\"SKIPPED\""
        }

        test("an address an account here holds turns the account down, and the sender learns so") {
            val name = name()
            userStore.create(name, "$name@example.test", password)
            created(UUID.randomUUID(), name(), email = "$name@example.test") shouldContain """"status":"REJECTED","reason":"EMAIL_TAKEN""""

            val other = name()
            val user = userStore.create(other, "$other@example.test", password).also { users.markEmailVerified(it.id) }
            peer.answer = { EventResult(it.seq, ResultStatus.REJECTED, "EMAIL_TAKEN") }
            accountSync.emailConfirmed(user.id)
            delivery.deliver()
            links.find(user.id, "MediaLog")!!.status shouldBe LinkStatus.EMAIL_TAKEN
            // The other member took it.
            links.find(user.id, "PlaceLog")!!.status shouldBe LinkStatus.ACTIVE
        }

        test("an account a member could not make for another reason says so") {
            val name = name()
            val user = userStore.create(name, "$name@example.test", password).also { users.markEmailVerified(it.id) }
            peer.answer = { EventResult(it.seq, ResultStatus.REJECTED, "UNSUPPORTED") }
            accountSync.emailConfirmed(user.id)
            delivery.deliver()
            links.find(user.id, "MediaLog")!!.status shouldBe LinkStatus.FAILED
        }

        test("the backfill sends every confirmed account a member does not have yet, but not the administrator's or unconfirmed ones") {
            val name = name()
            val user = userStore.create(name, "$name@example.test", password).also { users.markEmailVerified(it.id) }
            val unconfirmed = name().let { userStore.create(it, "$it@example.test", password) }
            accountSync.backfill()
            delivery.deliver()
            members.all().forEach { member ->
                member.delivered.count { it.type == PeerEventType.ACCOUNT_CREATED.name && it.accountId == user.id } shouldBe 1
                member.delivered.none { it.accountId == unconfirmed.id } shouldBe true
                member.delivered.none { it.accountId == users.findByUsernameIgnoreCase("admin")!!.id } shouldBe true
            }
            // Once sent, never again.
            members.reset()
            accountSync.backfill()
            delivery.deliver()
            members.all().forEach { member -> member.delivered.none { it.accountId == user.id } shouldBe true }
        }

        test("an account here already, e.g. from another member, is kept with the sender from then on") {
            val account = UUID.randomUUID()
            val name = name()
            created(account, name, from = "PlaceLog") shouldContain "\"status\":\"APPLIED\""
            created(account, name) shouldContain "\"status\":\"SKIPPED\""
            links.find(account, "MediaLog")!!.status shouldBe LinkStatus.ACTIVE
            val renamed = name()
            receive(PeerEventType.ACCOUNT_UPDATED, account, mapOf("fields" to mapOf("username" to renamed), "versions" to mapOf("username" to 2)))
            users.findById(account)!!.username shouldBe renamed
        }

        test("an account deleted here goes in every member, and none brings it back") {
            val user = linkedUser()
            userStore.deleteAccount(user.id, password) shouldBe true
            delivery.deliver()
            members.all().forEach { member -> member.delivered.single { it.type == PeerEventType.ACCOUNT_DELETED.name && it.accountId == user.id } }
            created(user.id, user.username) shouldContain """"status":"REJECTED","reason":"DELETED""""
            users.findById(user.id) shouldBe null
        }

        test("an account deleted in a member is deleted here, and a moderator's deletion goes everywhere too") {
            val account = UUID.randomUUID()
            created(account, name())
            receive(PeerEventType.ACCOUNT_DELETED, account, emptyMap<String, Any>()) shouldContain "\"status\":\"APPLIED\""
            users.findById(account) shouldBe null

            val user = linkedUser()
            userStore.deleteAccountAsStaff(users.findByUsernameIgnoreCase("admin")!!.id, user.id)
            sent(PeerEventType.ACCOUNT_DELETED, user.id).size shouldBe 1
        }

        test("two changes of one field at once go out with two versions, one after the other") {
            val user = linkedUser()
            val firstChanged = CountDownLatch(1)
            val firstMayCommit = CountDownLatch(1)
            val first = thread {
                transaction.executeWithoutResult {
                    accountSync.changed(user.id, AccountFields(language = "de"))
                    firstChanged.countDown()
                    firstMayCommit.await(10, TimeUnit.SECONDS)
                }
            }
            firstChanged.await(10, TimeUnit.SECONDS)
            val second = thread { transaction.executeWithoutResult { accountSync.changed(user.id, AccountFields(language = "en")) } }
            second.join(1_000)
            firstMayCommit.countDown()
            first.join(10_000)
            second.join(10_000)
            sent(PeerEventType.ACCOUNT_UPDATED, user.id).map { it.data.path("versions").path("language").asInt() } shouldBe listOf(2, 3)
        }

        test("a name an account here holds turns the account down") {
            val name = name()
            userStore.create(name, "$name@example.test", password)
            created(UUID.randomUUID(), name.uppercase(), email = "${name()}@example.test") shouldContain
                """"status":"REJECTED","reason":"USERNAME_TAKEN""""
        }

        test("a change of a kept account goes there with the field's next version") {
            val user = linkedUser()
            userStore.changePassword(user.id, password, "another correct horse battery") shouldNotBe null
            val event = sent(PeerEventType.ACCOUNT_UPDATED, user.id).single()
            event.data.path("versions").path("passwordHash").asInt() shouldBe 2
            event.data.path("fields").path("passwordHash").asString() shouldStartWith "{bcrypt}"
            event.data.path("fields").has("username") shouldBe false

            userStore.updateProfile(user.id, UpdateProfileRequest(null, Gender.DIVERSE, "AT"))
            val profile = sent(PeerEventType.ACCOUNT_UPDATED, user.id).last().data
            profile.path("fields").path("gender").asString() shouldBe "DIVERSE"
            profile.path("fields").path("country").asString() shouldBe "AT"
            profile.path("cleared").toString() shouldContain "birthDate"
        }

        test("a new password from there ends the sessions here") {
            val account = UUID.randomUUID()
            created(account, name())
            val before = users.findById(account)!!.sessionVersion
            val hash = passwordEncoder.encode("a new and long password")!!
            receive(PeerEventType.ACCOUNT_UPDATED, account, mapOf("fields" to mapOf("passwordHash" to hash), "versions" to mapOf("passwordHash" to 2)))
            val user = users.findById(account)!!
            user.passwordHash shouldBe hash
            user.sessionVersion shouldBe before + 1
        }

        test("the later version of a field wins, and at the same version the app the account began in") {
            // Begun there: at the same version, what comes from there wins.
            val there = UUID.randomUUID()
            created(there, name())
            val fromThere = name()
            receive(PeerEventType.ACCOUNT_UPDATED, there, mapOf("fields" to mapOf("username" to fromThere), "versions" to mapOf("username" to 1)))
            users.findById(there)!!.username shouldBe fromThere

            // Begun here: at the same version, what is here stays; a later one is taken.
            val here = linkedUser()
            receive(PeerEventType.ACCOUNT_UPDATED, here.id, mapOf("fields" to mapOf("username" to name()), "versions" to mapOf("username" to 1)))
            users.findById(here.id)!!.username shouldBe here.username
            val later = name()
            receive(PeerEventType.ACCOUNT_UPDATED, here.id, mapOf("fields" to mapOf("username" to later), "versions" to mapOf("username" to 2)))
            users.findById(here.id)!!.username shouldBe later
            // An older one changes nothing.
            receive(PeerEventType.ACCOUNT_UPDATED, here.id, mapOf("fields" to mapOf("username" to name()), "versions" to mapOf("username" to 1)))
            users.findById(here.id)!!.username shouldBe later
        }

        test("what comes from a member is not sent back to it") {
            val account = UUID.randomUUID()
            created(account, name())
            receive(PeerEventType.ACCOUNT_UPDATED, account, mapOf("fields" to mapOf("language" to "en"), "versions" to mapOf("language" to 2)))
            users.findById(account)!!.language shouldBe "en"
            dsl.fetchCount(PEER_OUTBOX, PEER_OUTBOX.ACCOUNT_ID.eq(account).and(PEER_OUTBOX.MEMBER.eq("MediaLog"))) shouldBe 0
            sent(PeerEventType.ACCOUNT_UPDATED, account).size shouldBe 0
        }
    }

    private companion object {
        val EPOCH: UUID = UUID.randomUUID()
        val ALL_FIELDS = listOf("username", "email", "passwordHash", "language", "birthDate", "gender", "country")
    }
}
