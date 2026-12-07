package it.pieper.moneylog.peer

import it.pieper.loglib.federation.FederatedUser
import it.pieper.loglib.federation.FederationActivity
import it.pieper.loglib.federation.FederationTerms
import it.pieper.loglib.federation.FederationUsers
import it.pieper.loglib.peer.AccountFields
import it.pieper.loglib.peer.PeerTermsVersion
import it.pieper.moneylog.Gender
import it.pieper.moneylog.auth.application.TokenService
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.legal.TermsService
import it.pieper.moneylog.moderation.ActivityAction
import it.pieper.moneylog.moderation.ActivityLog
import it.pieper.moneylog.moderation.ActivityTarget
import it.pieper.moneylog.spokenLanguage
import org.springframework.stereotype.Component
import java.time.LocalDate
import java.util.UUID

/** MoneyLog's accounts as the federation reads and writes them, straight to the table, so nothing goes back. */
@Component
class AppFederationUsers(
    private val users: UserRepository,
    private val tokens: TokenService,
) : FederationUsers {
    override fun find(id: UUID): FederatedUser? = users.findById(id)?.let {
        FederatedUser(it.id, it.username, it.email, it.passwordHash, it.language, it.birthDate, it.gender, it.country, it.emailVerified, it.admin)
    }

    override fun idByUsername(username: String) = users.findByUsernameIgnoreCase(username)?.id

    override fun idByEmail(email: String) = users.findByEmailIgnoreCase(email)?.id

    override fun create(id: UUID, fields: AccountFields) {
        users.create(fields.username!!, fields.email!!, fields.passwordHash!!, fields.birthDate, fields.gender ?: Gender.UNSPECIFIED, id)
        users.markEmailVerified(id)
        users.updateLanguage(id, spokenLanguage(fields.language))
        if (fields.country != null) users.updateProfile(id, fields.birthDate, fields.gender ?: Gender.UNSPECIFIED, fields.country)
    }

    override fun setUsername(id: UUID, username: String) = users.updateUsername(id, username)

    override fun setEmail(id: UUID, email: String) = users.updateEmail(id, email)

    override fun setPasswordHash(id: UUID, hash: String) = users.updatePasswordHash(id, hash)

    override fun setLanguage(id: UUID, language: String?) = users.updateLanguage(id, spokenLanguage(language))

    override fun setProfile(id: UUID, birthDate: LocalDate?, gender: Gender, country: String?) = users.updateProfile(id, birthDate, gender, country)

    override fun delete(id: UUID) {
        users.delete(id)
    }

    override fun endSessions(id: UUID) {
        users.findById(id)?.let(tokens::revokeAllSessions)
    }
}

/** MoneyLog's terms of service as the federation keeps them alike in every member. */
@Component
class AppFederationTerms(private val terms: TermsService) : FederationTerms {
    override fun acceptedVersions(userId: UUID) = terms.acceptedVersions(userId)

    override fun acceptInForce(userId: UUID, language: String) = terms.acceptInForce(userId, language)

    override fun takeAcceptance(userId: UUID, version: LocalDate, language: String) = terms.takeAcceptanceFromPeer(userId, version, language)

    override fun take(version: PeerTermsVersion) = terms.takeFromPeer(version)

    override fun takeLanguage(version: LocalDate, language: String, text: String) = terms.takeLanguageFromPeer(version, language, text)

    override fun takeWithdrawal(version: LocalDate) = terms.takeWithdrawalFromPeer(version)

    override fun inForce(today: LocalDate) = terms.inForce(today)?.let { terms.asPeerVersion(it.version) }

    override val alreadyThere = TermsService.ALREADY_THERE
}

/** What the federation notes in MoneyLog's activity log for the administrator. */
@Component
class AppFederationActivity(private val activity: ActivityLog) : FederationActivity {
    override fun conflict(label: String, reason: String) {
        activity.record(null, ActivityAction.PEER_CONFLICT, ActivityTarget.USER, null, label, reason)
    }

    override fun accountCreated(id: UUID, username: String, member: String) {
        activity.record(id, ActivityAction.ACCOUNT_CREATED, ActivityTarget.USER, id, username, member)
    }

    override fun accountDeleted(id: UUID) {
        activity.record(null, ActivityAction.ACCOUNT_DELETED, ActivityTarget.USER, id)
    }
}
