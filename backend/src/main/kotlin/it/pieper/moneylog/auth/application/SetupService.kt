package it.pieper.moneylog.auth.application

import it.pieper.moneylog.auth.persistence.User
import it.pieper.moneylog.auth.persistence.UserRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

@ConfigurationProperties("moneylog.setup")
data class SetupProperties(
    /**
     * Sets the administrator's first password on startup instead of on the first visit, e.g. for
     * tests or an automated installation. Left empty, the first visitor chooses it.
     */
    val adminPassword: String = "",
    /** The administrator's email address that goes with [adminPassword]; taken as confirmed. */
    val adminEmail: String = "",
)

/**
 * MoneyLog starts with a built-in administrator without a password or email address. Until the
 * first visit sets them, nothing else works, so nobody can register or browse before the
 * installation has an owner.
 */
@Service
@EnableConfigurationProperties(SetupProperties::class)
class SetupService(
    private val users: UserRepository,
    private val userStore: UserStore,
    private val properties: SetupProperties,
    private val emailVerification: EmailVerificationService,
) {
    // Once set up, MoneyLog stays set up; only that direction is remembered.
    @Volatile
    private var setUp = false

    fun setupRequired(): Boolean {
        if (setUp) return false
        setUp = !users.adminWithoutPassword()
        return !setUp
    }

    /**
     * Returns the administrator and, in development while mail is switched off, the code that confirms
     * its address. An installation that cannot send emails yet takes the address as confirmed: sending
     * them is set up by the administrator, who has to get in first.
     */
    fun completeSetup(password: String, email: String): Pair<User, String?> =
        userStore.completeSetup(password, email, emailConfirmed = !emailVerification.available()).also { setUp = true }

    @EventListener(ApplicationReadyEvent::class)
    fun setUpFromConfiguration() {
        if (properties.adminPassword.isEmpty() || !setupRequired()) return
        check(properties.adminEmail.isNotBlank()) { "moneylog.setup.admin-password needs an address in moneylog.setup.admin-email." }
        userStore.completeSetup(properties.adminPassword, properties.adminEmail, emailConfirmed = true)
        setUp = true
        log.info("Set the administrator password and email address from moneylog.setup.")
    }

    private companion object {
        val log = LoggerFactory.getLogger(SetupService::class.java)
    }
}
