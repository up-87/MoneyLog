package it.pieper.moneylog.peer

import it.pieper.loglib.federation.MemberClient
import it.pieper.loglib.federation.Members
import it.pieper.loglib.federation.VerifiedSession
import it.pieper.loglib.peer.EventResult
import it.pieper.loglib.peer.PeerEvent
import it.pieper.loglib.peer.PeerTermsVersion
import it.pieper.loglib.peer.PeerUsername
import it.pieper.loglib.peer.ResultStatus
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.core.ParameterizedTypeReference
import org.springframework.web.client.ResourceAccessException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** A member of the federation as the tests play it: it records what it is sent and answers as told. */
class FakeMember(override val name: String) : MemberClient {
    @Volatile var reachable = true
    val delivered = CopyOnWriteArrayList<PeerEvent>()
    /** How the member answers an event; by default it takes it. */
    @Volatile var answer: (PeerEvent) -> EventResult = { EventResult(it.seq, ResultStatus.APPLIED) }

    /** Whether the member lets a name be claimed; by default it does. */
    @Volatile var grants: (String) -> Boolean = { true }
    val claimed = CopyOnWriteArrayList<PeerUsername>()
    /** The member's usernames, as its full list gives them. */
    @Volatile var names: List<PeerUsername> = emptyList()

    /** The member's versions of the terms. */
    @Volatile var termsList: List<PeerTermsVersion> = emptyList()

    /** The session a secret opens there; by default none. */
    @Volatile var sessions: (String) -> VerifiedSession? = { null }

    /** What the member answers to other GETs, by path. */
    @Volatile var answers: (String) -> Any? = { null }
    val asked = CopyOnWriteArrayList<String>()

    fun reset() {
        reachable = true
        delivered.clear()
        answer = { EventResult(it.seq, ResultStatus.APPLIED) }
        grants = { true }
        claimed.clear()
        names = emptyList()
        termsList = emptyList()
        answers = { null }
        asked.clear()
        sessions = { null }
    }

    override fun ping() = reachable

    override fun deliver(events: List<PeerEvent>): List<EventResult> {
        unreachable()
        delivered += events
        return events.map(answer)
    }

    override fun claimUsername(username: String, accountId: UUID): Boolean {
        unreachable()
        return grants(username).also { if (it) claimed += PeerUsername(username, accountId) }
    }

    override fun usernames(): List<PeerUsername> {
        unreachable()
        return names
    }

    override fun terms(): List<PeerTermsVersion> {
        unreachable()
        return termsList
    }

    override fun verifySession(secret: String): VerifiedSession? {
        unreachable()
        return sessions(secret)
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> get(path: String, type: ParameterizedTypeReference<T>): T? {
        unreachable()
        asked += path
        return answers(path) as T?
    }

    private fun unreachable() {
        if (!reachable) throw ResourceAccessException("$name is not reachable.")
    }
}

/** The members of the tests' federation: MediaLog and PlaceLog, as PeerTest configures them. */
class FakeMembers : Members {
    val mediaLog = FakeMember("MediaLog")
    val placeLog = FakeMember("PlaceLog")

    override fun all() = listOf(mediaLog, placeLog)

    override fun get(name: String) = all().firstOrNull { it.name == name }

    fun reset() = all().forEach(FakeMember::reset)
}

@TestConfiguration
class FakeMembersConfiguration {
    @Bean
    @Primary
    fun fakeMembers() = FakeMembers()
}
