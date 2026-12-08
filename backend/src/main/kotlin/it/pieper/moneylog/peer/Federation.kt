package it.pieper.moneylog.peer

import it.pieper.loglib.federation.AccountCreationAnswers
import it.pieper.loglib.federation.AccountLinks
import it.pieper.loglib.federation.AccountSync
import it.pieper.loglib.federation.Federation
import it.pieper.loglib.federation.FederationActivity
import it.pieper.loglib.federation.FederationMember
import it.pieper.loglib.federation.FederationTerms
import it.pieper.loglib.federation.FederationUsers
import it.pieper.loglib.federation.HttpMembers
import it.pieper.loglib.federation.MemberResultListener
import it.pieper.loglib.federation.Members
import it.pieper.loglib.federation.PeerAccounts
import it.pieper.loglib.federation.PeerDelivery
import it.pieper.loglib.federation.PeerInbox
import it.pieper.loglib.federation.PeerOutbox
import it.pieper.loglib.federation.PeerOutboxTable
import it.pieper.loglib.federation.PeerTerms
import it.pieper.loglib.federation.PeerTermsOutbox
import it.pieper.loglib.federation.PeerUsernames
import it.pieper.loglib.federation.SsoSessions
import it.pieper.moneylog.MoneyLogVersion
import org.jooq.DSLContext
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.ObjectMapper

/**
 * The Log apps of the same operator that share their accounts with this one (see "Federation" in
 * the README): the members, the key all of them sign with, and the internal port they reach this
 * app on. Without a key and a member there is no federation, and MoneyLog stands alone. The federation
 * itself is LogLib's; this app brings its configuration, its accounts and terms (FederationAdapters),
 * the internal port (PeerServer) and the schedule.
 */
@ConfigurationProperties("moneylog.federation")
class FederationProperties(
    key: String = "",
    port: Int = 9082,
    members: List<FederationMember> = emptyList(),
    singleSignOn: Boolean = true,
    cookieDomain: String = "",
) : Federation(OWN_NAME, key, port, members, singleSignOn, cookieDomain) {
    companion object {
        const val OWN_NAME = "MoneyLog"
    }
}

@Configuration
@EnableConfigurationProperties(FederationProperties::class)
class FederationConfiguration {
    @Bean
    fun members(federation: FederationProperties): Members = HttpMembers(federation, "MoneyLog/${MoneyLogVersion.current}")

    @Bean
    fun peerOutboxTable(dsl: DSLContext, json: ObjectMapper, transaction: TransactionTemplate) = PeerOutboxTable(dsl, json, transaction, OUTBOX_LOCK)

    @Bean
    fun peerOutbox(table: PeerOutboxTable, federation: FederationProperties, transactions: PlatformTransactionManager, delivery: ObjectProvider<PeerDelivery>) =
        PeerOutbox(table, federation, transactions) { member -> delivery.getObject().soon(member) }

    @Bean(destroyMethod = "close")
    fun peerDelivery(table: PeerOutboxTable, federation: FederationProperties, members: Members, listeners: List<MemberResultListener>) =
        PeerDelivery(table, federation, members, listeners)

    @Bean
    fun ssoSessions(dsl: DSLContext) = SsoSessions(dsl)

    @Bean
    fun accountLinks(dsl: DSLContext, json: ObjectMapper) = AccountLinks(dsl, json)

    @Bean
    fun accountCreationAnswers(links: AccountLinks) = AccountCreationAnswers(links)

    @Bean
    fun peerUsernames(dsl: DSLContext, federation: FederationProperties, members: Members, outbox: PeerOutbox, activity: FederationActivity, transaction: TransactionTemplate) =
        PeerUsernames(dsl, federation, members, outbox, activity, transaction)

    @Bean
    fun accountSync(federation: FederationProperties, links: AccountLinks, outbox: PeerOutbox, users: FederationUsers, terms: FederationTerms, transaction: TransactionTemplate) =
        AccountSync(federation, links, outbox, users, terms, transaction)

    @Bean
    fun peerAccounts(users: FederationUsers, links: AccountLinks, usernames: PeerUsernames, terms: FederationTerms, activity: FederationActivity) =
        PeerAccounts(users, links, usernames, terms, activity)

    @Bean
    fun peerTermsOutbox(outbox: PeerOutbox, links: AccountLinks) = PeerTermsOutbox(outbox, links)

    @Bean
    fun peerTerms(
        federation: FederationProperties,
        members: Members,
        terms: FederationTerms,
        users: FederationUsers,
        activity: FederationActivity,
        transaction: TransactionTemplate,
    ) = PeerTerms(federation, members, terms, users, activity, transaction)

    @Bean
    fun peerInbox(
        dsl: DSLContext,
        transaction: TransactionTemplate,
        accounts: PeerAccounts,
        usernames: PeerUsernames,
        terms: PeerTerms,
        json: ObjectMapper,
        activity: FederationActivity,
        sessions: SingleSignOnService,
    ) = PeerInbox(dsl, transaction, accounts.handlers(json) + usernames.handlers() + terms.handlers(json) + sessions.handlers()) { member, event ->
        activity.conflict("${event.type} ($member)", "FAILED")
    }

    private companion object {
        /** The advisory lock that orders the outbox; any number no other part of MoneyLog uses. */
        const val OUTBOX_LOCK = 7301455L
    }
}

/** What the federation does on its own: delivering, sending the accounts members lack, and comparing names and terms. */
@Component
class FederationJobs(
    private val delivery: PeerDelivery,
    private val accounts: AccountSync,
    private val usernames: PeerUsernames,
    private val terms: PeerTerms,
) {
    @Scheduled(initialDelayString = "PT15S", fixedDelayString = "PT15S")
    fun deliver() = delivery.deliver()

    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT5M")
    fun backfill() = accounts.backfill()

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT24H")
    fun reconcile() {
        usernames.reconcile()
        terms.reconcile()
    }
}
