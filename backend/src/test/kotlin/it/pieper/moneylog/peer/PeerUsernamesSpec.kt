package it.pieper.moneylog.peer

import it.pieper.loglib.federation.PeerDelivery
import it.pieper.loglib.federation.PeerUsernames
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import it.pieper.loglib.peer.PeerEventType
import it.pieper.loglib.peer.PeerUsername
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.jooq.tables.references.ACTIVITY_LOG
import it.pieper.moneylog.jooq.tables.references.PEER_INBOX
import it.pieper.moneylog.jooq.tables.references.PEER_OUTBOX
import it.pieper.moneylog.jooq.tables.references.PEER_USERNAMES
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

@PeerTest
class PeerUsernamesSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var peerUsernames: PeerUsernames
    @Autowired private lateinit var members: FakeMembers
    private val peer get() = members.mediaLog
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var transaction: TransactionTemplate
    @Autowired private lateinit var delivery: PeerDelivery

    private val password = "correct horse battery staple"

    private fun name() = "n" + UUID.randomUUID().toString().replace("-", "").take(12)

    private fun held(name: String, account: UUID = UUID.randomUUID(), member: String = PEER_TEST_SENDER) {
        dsl.insertInto(PEER_USERNAMES)
            .set(PEER_USERNAMES.MEMBER, member)
            .set(PEER_USERNAMES.USERNAME_KEY, name.lowercase())
            .set(PEER_USERNAMES.USERNAME, name)
            .set(PEER_USERNAMES.ACCOUNT_ID, account)
            .execute()
    }

    private fun waiting(type: PeerEventType, account: UUID) =
        dsl.selectFrom(PEER_OUTBOX).where(PEER_OUTBOX.TYPE.eq(type.name), PEER_OUTBOX.ACCOUNT_ID.eq(account)).fetch()

    private fun sendEvent(type: PeerEventType, account: UUID, username: String): String {
        dsl.deleteFrom(PEER_INBOX).execute()
        val body = """{"epoch":"${UUID.randomUUID()}","events":[{"seq":1,"type":"$type","accountId":"$account","data":{"username":"$username"}}]}"""
        return mockMvc.perform(
            post("/peer/events").contentType(MediaType.APPLICATION_JSON).content(body).fromPeer("POST", "/peer/events", body),
        ).andExpect(status().isOk).andReturn().response.contentAsString
    }

    init {
        beforeTest { members.reset() }

        test("a name the sister app holds is taken here too, whatever its case") {
            val name = name()
            held(name.replaceFirstChar(Char::uppercase))
            shouldThrow<IllegalArgumentException> { userStore.create(name, "$name@example.test", password) }
                .message shouldBe "Username is already taken."
            users.findByUsernameIgnoreCase(name) shouldBe null
        }

        test("a name the sister app turns down leaves no account behind") {
            val name = name()
            peer.grants = { it != name }
            shouldThrow<IllegalArgumentException> { userStore.create(name, "$name@example.test", password) }
                .message shouldBe "Username is already taken."
            users.findByUsernameIgnoreCase(name) shouldBe null
        }

        test("a new account claims its name at the sister app with its id") {
            val name = name()
            val user = userStore.create(name, "$name@example.test", password)
            peer.claimed shouldContain PeerUsername(name, user.id)
        }

        test("while the sister app cannot be reached, the name is taken here and claimed there later") {
            peer.reachable = false
            val name = name()
            val user = userStore.create(name, "$name@example.test", password)
            users.findById(user.id)!!.username shouldBe name
            waiting(PeerEventType.USERNAME_CLAIMED, user.id).single().data!!.data() shouldContain name
        }

        test("a registration that fails after its name was claimed there gives the name back") {
            val name = name()
            val id = UUID.randomUUID()
            runCatching {
                transaction.executeWithoutResult {
                    peerUsernames.claim(name, id)
                    error("e.g. the confirmation email could not be sent")
                }
            }
            peer.claimed shouldContain PeerUsername(name, id)
            delivery.deliver()
            peer.delivered.filter { it.accountId == id }.map { it.type } shouldContainExactly listOf(PeerEventType.USERNAME_RELEASED.name)
        }

        test("renaming claims the new name, deleting gives the name back") {
            val name = name()
            val user = userStore.create(name, "$name@example.test", password)
            val renamed = name()
            userStore.changeUsername(user.id, renamed, password)
            peer.claimed shouldContain PeerUsername(renamed, user.id)

            peer.reachable = false
            userStore.deleteAccount(user.id, password) shouldBe true
            waiting(PeerEventType.USERNAME_RELEASED, user.id).map { it.member }.toSet() shouldBe setOf("MediaLog", "PlaceLog")
            waiting(PeerEventType.USERNAME_RELEASED, user.id).first().data!!.data() shouldContain renamed
        }

        test("the sister app's claim is granted for a free name and replaces its account's earlier one") {
            val account = UUID.randomUUID()
            val first = name()
            val second = name()
            fun claim(name: String) = mockMvc.perform(
                post("/peer/usernames/claim").contentType(MediaType.APPLICATION_JSON)
                    .content("""{"username":"$name","accountId":"$account"}""")
                    .fromPeer("POST", "/peer/usernames/claim", """{"username":"$name","accountId":"$account"}"""),
            ).andExpect(status().isOk).andReturn().response.contentAsString

            claim(first) shouldContain "\"granted\":true"
            claim(second) shouldContain "\"granted\":true"
            dsl.select(PEER_USERNAMES.USERNAME).from(PEER_USERNAMES).where(PEER_USERNAMES.ACCOUNT_ID.eq(account))
                .fetch(PEER_USERNAMES.USERNAME) shouldContainExactly listOf(second)

            val taken = name()
            userStore.create(taken, "$taken@example.test", password)
            claim(taken.uppercase()) shouldContain "\"granted\":false"
            claim("admin") shouldContain "\"granted\":false"
        }

        test("a name another member holds for another account is not granted, one it holds for the same account is") {
            val account = UUID.randomUUID()
            val name = name()
            held(name, account, member = "PlaceLog")
            fun claim(id: UUID) = mockMvc.perform(
                post("/peer/usernames/claim").contentType(MediaType.APPLICATION_JSON)
                    .content("""{"username":"$name","accountId":"$id"}""")
                    .fromPeer("POST", "/peer/usernames/claim", """{"username":"$name","accountId":"$id"}"""),
            ).andExpect(status().isOk).andReturn().response.contentAsString
            claim(UUID.randomUUID()) shouldContain "\"granted\":false"
            claim(account) shouldContain "\"granted\":true"
        }

        test("a name is claimed at every member, and refused by one it is taken") {
            val name = name()
            members.placeLog.grants = { it != name }
            shouldThrow<IllegalArgumentException> { userStore.create(name, "$name@example.test", password) }
            users.findByUsernameIgnoreCase(name) shouldBe null
            // What the first member granted is given back.
            delivery.deliver()
            peer.delivered.any { it.type == PeerEventType.USERNAME_RELEASED.name && it.data.path("username").asString() == name } shouldBe true
        }

        test("a name claimed later that is held here is turned down and noted for the administrator") {
            val name = name()
            userStore.create(name, "$name@example.test", password)
            sendEvent(PeerEventType.USERNAME_CLAIMED, UUID.randomUUID(), name) shouldContain
                """"status":"REJECTED","reason":"USERNAME_TAKEN""""
            dsl.fetchExists(ACTIVITY_LOG, ACTIVITY_LOG.ACTION.eq("PEER_CONFLICT"), ACTIVITY_LOG.TARGET_LABEL.eq(name)) shouldBe true
        }

        test("a name given back there is free here") {
            val account = UUID.randomUUID()
            val name = name()
            held(name, account)
            sendEvent(PeerEventType.USERNAME_RELEASED, account, name) shouldContain "APPLIED"
            peerUsernames.takenByOther(name, null) shouldBe false
        }

        test("the full list holds every account but the administrator, and the sister app's replaces what was known") {
            val name = name()
            userStore.create(name, "$name@example.test", password)
            val list = mockMvc.perform(get("/peer/usernames").fromPeer("GET", "/peer/usernames"))
                .andExpect(status().isOk).andReturn().response.contentAsString
            list shouldContain "\"username\":\"$name\""
            list shouldNotContain "\"username\":\"admin\""

            val stale = name()
            held(stale)
            val fresh = PeerUsername(name(), UUID.randomUUID())
            peer.names = listOf(fresh)
            peerUsernames.reconcile()
            dsl.select(PEER_USERNAMES.USERNAME).from(PEER_USERNAMES).where(PEER_USERNAMES.MEMBER.eq(PEER_TEST_SENDER)).fetch(PEER_USERNAMES.USERNAME).let {
                it shouldContain fresh.username
                it shouldNotContain stale
            }
        }
    }
}
