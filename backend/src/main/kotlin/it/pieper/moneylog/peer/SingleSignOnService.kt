package it.pieper.moneylog.peer

import it.pieper.loglib.federation.CookieScope
import it.pieper.loglib.federation.MemberEventHandler
import it.pieper.loglib.federation.Members
import it.pieper.loglib.federation.PeerOutbox
import it.pieper.loglib.federation.SessionToken
import it.pieper.loglib.federation.SingleSignOn
import it.pieper.loglib.federation.SsoSessions
import it.pieper.loglib.federation.VerifiedSession
import it.pieper.loglib.federation.handler
import it.pieper.loglib.peer.EventResult
import it.pieper.loglib.peer.PeerEventType
import it.pieper.loglib.peer.ResultStatus
import it.pieper.moneylog.auth.persistence.RefreshTokenRepository
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.settings.InstallationSettings
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.http.ResponseCookie
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.client.RestClientException
import java.util.UUID

/**
 * Signing in once for every app of the federation under the same domain (LogLib's [SingleSignOn]):
 * a sign-in here opens a session of the federation and sets its cookie; without a session of its
 * own, a browser with that cookie gets one from the app that issued it; signing out ends it in all.
 * The session's id is the refresh family of its sessions in every app.
 */
@Service
class SingleSignOnService(
    private val federation: FederationProperties,
    private val sessions: SsoSessions,
    private val members: Members,
    private val outbox: PeerOutbox,
    private val refreshTokens: RefreshTokenRepository,
    private val users: UserRepository,
    private val settings: InstallationSettings,
    environment: Environment,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val secure = !environment.acceptsProfiles(Profiles.of("dev", "test"))

    /** Where the cookie goes; null while there is no signing in once. */
    private fun scope(): CookieScope? = federation.sessionCookieScope(settings.mail().linkBaseUrl)

    /** A sign-in of [userId]: the refresh family of its session, and the cookie that opens it in the other apps. */
    @Transactional
    fun signIn(userId: UUID): Pair<UUID, ResponseCookie?> {
        val scope = scope() ?: return UUID.randomUUID() to null
        val (id, secret) = sessions.create(userId)
        return id to SingleSignOn.cookie(SessionToken(FederationProperties.OWN_NAME, secret).toString(), scope, secure)
    }

    /** The session the browser's cookie opens for an account kept here; null without one, or while its app cannot say. */
    fun session(request: HttpServletRequest): VerifiedSession? {
        scope() ?: return null
        val value = request.cookies?.firstOrNull { it.name == SingleSignOn.SESSION_COOKIE }?.value ?: return null
        val token = SessionToken.parse(value) ?: return null
        val session = if (token.issuer == FederationProperties.OWN_NAME) sessions.verify(token.secret)
        else try {
            members.get(token.issuer)?.verifySession(token.secret)
        } catch (unreachable: RestClientException) {
            log.info("{} cannot say whether a session holds: {}", token.issuer, unreachable.message)
            null
        }
        return session?.takeIf { users.findById(it.accountId) != null }
    }

    /** Ends the session of the refresh family [sessionId] here and in every member; the cookie that clears it, if there is one. */
    @Transactional
    fun signOut(sessionId: UUID?, accountId: UUID?): ResponseCookie? {
        val scope = scope() ?: return null
        if (sessionId != null && accountId != null) end(listOf(sessionId), accountId)
        return SingleSignOn.clear(scope, secure)
    }

    /** Ends every session of the federation [accountId] has from here, e.g. when all its sessions end. */
    @Transactional
    fun endAll(accountId: UUID) = end(sessions.endAll(accountId), accountId)

    /** The answer to a member asking whether [secret] opens a session issued here. */
    @Transactional(readOnly = true)
    fun verify(secret: String): VerifiedSession? = sessions.verify(secret)

    private fun end(ids: List<UUID>, accountId: UUID) = ids.forEach { id ->
        sessions.end(id)
        refreshTokens.deleteFamily(id)
        outbox.enqueue(PeerEventType.SESSION_ENDED, accountId, mapOf("session" to id.toString()))
    }

    /** A member ended a session: its sessions here end with it. */
    fun handlers(): List<MemberEventHandler> = listOf(
        handler(PeerEventType.SESSION_ENDED) { _, event ->
            val id = UUID.fromString(event.data.path("session").asString())
            sessions.end(id)
            refreshTokens.deleteFamily(id)
            EventResult(event.seq, ResultStatus.APPLIED)
        },
    )

    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT24H")
    @Transactional
    fun removeExpired() = sessions.deleteExpired()
}
