package it.pieper.moneylog.peer

import it.pieper.loglib.federation.PeerDelivery
import it.pieper.loglib.federation.PeerOutbox
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import it.pieper.loglib.peer.PeerEventType
import it.pieper.moneylog.jooq.tables.references.PEER_INBOX
import it.pieper.moneylog.jooq.tables.references.PEER_OUTBOX
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.support.TransactionTemplate
import it.pieper.moneylog.jooq.tables.references.ACTIVITY_LOG
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@PeerTest
class PeerOutboxSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var outbox: PeerOutbox
    @Autowired private lateinit var delivery: PeerDelivery
    @Autowired private lateinit var members: FakeMembers
    private val peer get() = members.mediaLog
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var transaction: TransactionTemplate

    private fun waiting() = dsl.selectFrom(PEER_OUTBOX).orderBy(PEER_OUTBOX.SEQ).fetch()

    init {
        beforeTest {
            members.reset()
            delivery.deliver()
            dsl.deleteFrom(PEER_OUTBOX).execute()
        }

        test("what is enqueued goes over in order and leaves the outbox") {
            val account = UUID.randomUUID()
            transaction.executeWithoutResult {
                outbox.enqueue(PeerEventType.USERNAME_CLAIMED, account, mapOf("username" to "first"))
                outbox.enqueue(PeerEventType.USERNAME_RELEASED, account, mapOf("username" to "second"))
            }
            delivery.deliver()

            peer.delivered.filter { it.accountId == account }.map { it.type } shouldContainExactly
                listOf(PeerEventType.USERNAME_CLAIMED.name, PeerEventType.USERNAME_RELEASED.name)
            peer.delivered.first { it.accountId == account }.data.path("username").asString() shouldBe "first"
            waiting().size shouldBe 0
        }

        test("while the sister app cannot be reached, the events wait and go once it can") {
            peer.reachable = false
            val account = UUID.randomUUID()
            transaction.executeWithoutResult { outbox.enqueue(PeerEventType.USERNAME_CLAIMED, account, mapOf("username" to "later")) }
            delivery.deliver()

            waiting().map { it.accountId } shouldContainExactly listOf(account)
            waiting().single().attempts!! shouldBeGreaterThanOrEqual 1

            peer.reachable = true
            delivery.deliver()
            waiting().size shouldBe 0
            peer.delivered.map { it.accountId } shouldContainExactly listOf(account)
        }

        test("nothing is enqueued when the caller's transaction is rolled back") {
            val account = UUID.randomUUID()
            runCatching {
                transaction.executeWithoutResult {
                    outbox.enqueue(PeerEventType.USERNAME_CLAIMED, account, mapOf("username" to "never"))
                    error("rolled back")
                }
            }
            waiting().size shouldBe 0
        }

        test("an event delivered twice is taken once, and one this version does not know is turned down") {
            dsl.deleteFrom(PEER_INBOX).execute()
            val account = UUID.randomUUID()
            // A sister app of a later version may send what this one cannot do yet.
            val body = """{"epoch":"${UUID.randomUUID()}","events":[
                {"seq":1,"type":"FROM_A_LATER_VERSION","accountId":"$account","data":{}},
                {"seq":2,"type":"FROM_A_LATER_VERSION","accountId":"$account","data":{}}
            ]}"""
            fun send() = mockMvc.perform(
                post("/peer/events").contentType(MediaType.APPLICATION_JSON).content(body).fromPeer("POST", "/peer/events", body),
            ).andExpect(status().isOk).andReturn().response.contentAsString

            send() shouldContain """{"seq":1,"status":"REJECTED","reason":"UNSUPPORTED"}"""
            val again = send()
            again shouldContain """{"seq":1,"status":"SKIPPED""""
            again shouldContain """{"seq":2,"status":"SKIPPED""""
            dsl.select(PEER_INBOX.LAST_SEQ).from(PEER_INBOX).fetchSingle(PEER_INBOX.LAST_SEQ) shouldBe 2L
        }

        test("a change made while an earlier one is still open goes out after it, so the sister app never skips the earlier") {
            val first = UUID.randomUUID()
            val second = UUID.randomUUID()
            peer.reachable = false
            val firstEnqueued = CountDownLatch(1)
            val firstMayCommit = CountDownLatch(1)
            val opener = thread {
                transaction.executeWithoutResult {
                    outbox.enqueue(PeerEventType.USERNAME_CLAIMED, first, mapOf("username" to "first"))
                    firstEnqueued.countDown()
                    firstMayCommit.await(10, TimeUnit.SECONDS)
                }
            }
            firstEnqueued.await(10, TimeUnit.SECONDS)
            val follower = thread {
                transaction.executeWithoutResult { outbox.enqueue(PeerEventType.USERNAME_CLAIMED, second, mapOf("username" to "second")) }
            }
            // The later change waits for the open one instead of overtaking it.
            follower.join(1_000)
            follower.isAlive shouldBe true
            dsl.fetchCount(PEER_OUTBOX, PEER_OUTBOX.ACCOUNT_ID.eq(second)) shouldBe 0
            firstMayCommit.countDown()
            opener.join(10_000)
            follower.join(10_000)
            waiting().filter { it.member == PEER_TEST_SENDER }.map { it.accountId } shouldContainExactly listOf(first, second)
        }

        test("an event the sister app cannot take, again and again, is turned down and noted instead of holding up the rest") {
            dsl.deleteFrom(PEER_INBOX).execute()
            val account = UUID.randomUUID()
            // A gender this version does not know: the event cannot be read.
            val body = """{"epoch":"${UUID.randomUUID()}","events":[
                {"seq":1,"type":"ACCOUNT_CREATED","accountId":"$account","data":{"fields":{"username":"x","gender":"NO_SUCH"},"versions":{}}}
            ]}"""
            fun send() = mockMvc.perform(
                post("/peer/events").contentType(MediaType.APPLICATION_JSON).content(body).fromPeer("POST", "/peer/events", body),
            ).andExpect(status().isOk).andReturn().response.contentAsString
            send() shouldBe """{"results":[]}"""
            send() shouldBe """{"results":[]}"""
            send() shouldContain """{"seq":1,"status":"REJECTED","reason":"FAILED"}"""
            dsl.fetchExists(ACTIVITY_LOG, ACTIVITY_LOG.ACTION.eq("PEER_CONFLICT"), ACTIVITY_LOG.DETAIL.eq("FAILED")) shouldBe true
        }

        test("after the sister app started anew, its numbers count from wherever they are") {
            dsl.deleteFrom(PEER_INBOX).execute()
            val account = UUID.randomUUID()
            fun send(epoch: UUID, seq: Long): String {
                val body = """{"epoch":"$epoch","events":[{"seq":$seq,"type":"FROM_A_LATER_VERSION","accountId":"$account","data":{}}]}"""
                return mockMvc.perform(
                    post("/peer/events").contentType(MediaType.APPLICATION_JSON).content(body).fromPeer("POST", "/peer/events", body),
                ).andExpect(status().isOk).andReturn().response.contentAsString
            }
            send(UUID.randomUUID(), 40) shouldContain "REJECTED"
            // E.g. its database came back from a backup: lower numbers, but a new start.
            send(UUID.randomUUID(), 3) shouldContain "REJECTED"
        }
    }
}
