package it.pieper.moneylog.auth.application

import it.pieper.loglib.auth.UsernamePolicy
import it.pieper.loglib.peer.AccountFields
import it.pieper.moneylog.ENGLISH
import it.pieper.moneylog.Gender
import it.pieper.moneylog.languages
import it.pieper.moneylog.spokenLanguage
import it.pieper.moneylog.auth.persistence.ListedUser
import it.pieper.moneylog.auth.persistence.Role
import it.pieper.moneylog.auth.persistence.User
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.auth.api.ProfileResponse
import it.pieper.moneylog.auth.api.UpdateProfileRequest
import it.pieper.moneylog.auth.security.AccountThrottle
import it.pieper.moneylog.legal.TermsService
import it.pieper.moneylog.moderation.ActivityAction
import it.pieper.moneylog.moderation.ActivityLog
import it.pieper.moneylog.moderation.ActivityTarget
import it.pieper.moneylog.moderation.EmailBlocks
import it.pieper.loglib.federation.AccountSync
import it.pieper.loglib.federation.PeerUsernames
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.time.LocalDate
import java.util.UUID

/** An account that waits for its address to be confirmed; [code] only in development while mail is switched off. */
data class PendingAccount(val username: String, val email: String, val code: String?)

@Service
class UserStore(
    private val passwordEncoder: PasswordEncoder,
    private val userRepository: UserRepository,
    private val emailVerification: EmailVerificationService,
    private val emailBlocks: EmailBlocks,
    private val activity: ActivityLog,
    private val throttle: AccountThrottle,
    private val terms: TermsService,
    private val peerUsernames: PeerUsernames,
    private val accountSync: AccountSync,
) {
    /**
     * Creates the account and starts the confirmation of its email address: both or neither, so no
     * account stays behind whose code could not be sent. Returns the code in development while mail
     * is switched off.
     *
     * An address that has an account already gets no second one, which the answer does not tell:
     * it is the same as for a new account, and no email goes anywhere.
     * Names are public, so a taken one is said. Once its address is confirmed, the account is kept in
     * every app of the federation (AccountSync).
     */
    @Transactional
    fun register(
        username: String,
        email: String,
        password: String,
        birthDate: LocalDate?,
        acceptedTerms: Boolean,
        gender: Gender = Gender.UNSPECIFIED,
    ): PendingAccount {
        require(acceptedTerms) { "Please read and agree to the terms of service." }
        require(birthDate == null || !birthDate.isAfter(LocalDate.now().minusYears(MINIMUM_AGE))) { "You must be at least 13 years old." }
        require(!emailBlocks.blocked(email)) { BLOCKED_EMAIL }
        require(emailVerification.available()) { "Registration is not possible yet: this MoneyLog cannot send emails." }
        val normalizedUsername = UsernamePolicy.normalizeAndValidate(username)
        val normalizedEmail = normalizeEmail(email)
        passwordPolicy.validate(password, normalizedUsername, normalizedEmail)
        validateBirthDate(birthDate)
        require(!usernameTaken(normalizedUsername)) { "Username is already taken." }
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            // Hash anyway, so the answer takes as long as for a new account.
            passwordEncoder.encode(password)
            return PendingAccount(normalizedUsername, normalizedEmail, null)
        }
        val language = spokenLanguage(LocaleContextHolder.getLocale().language)
        val user = create(normalizedUsername, normalizedEmail, password, birthDate, gender, language)
        activity.record(user.id, ActivityAction.ACCOUNT_CREATED, ActivityTarget.USER, user.id, user.username)
        return PendingAccount(user.username, normalizedEmail, emailVerification.start(user))
    }

    /**
     * A new account in [language], which accepts the terms in force as read in it; it can sign in
     * once its owner confirmed the email address.
     */
    @Transactional
    fun create(
        username: String,
        email: String,
        password: String,
        birthDate: LocalDate? = null,
        gender: Gender = Gender.UNSPECIFIED,
        language: String = ENGLISH,
    ): User {
        val normalizedUsername = UsernamePolicy.normalizeAndValidate(username)
        val normalizedEmail = normalizeEmail(email)

        passwordPolicy.validate(password, normalizedUsername, normalizedEmail)
        validateBirthDate(birthDate)
        require(!usernameTaken(normalizedUsername)) { "Username is already taken." }
        require(!userRepository.existsByEmailIgnoreCase(normalizedEmail)) { "Email is already registered." }

        // The sister app holds the name for this account before it exists, so a refusal leaves nothing behind.
        val id = UUID.randomUUID()
        peerUsernames.claim(normalizedUsername, id)
        val user = userRepository.create(
            normalizedUsername,
            normalizedEmail,
            requireNotNull(passwordEncoder.encode(password)),
            birthDate,
            gender,
            id,
        )
        if (language != user.language) userRepository.updateLanguage(user.id, language)
        terms.acceptInForce(user.id, language)
        return user.copy(language = language)
    }

    @Transactional(readOnly = true)
    fun authenticate(login: String, password: String): User? {
        if (login.length > MAX_EMAIL_LENGTH || !isPasswordSizeAllowed(password)) return null
        // Usernames are letters and digits only, so anything with an @ can only be an email address.
        val user = if ('@' in login) userRepository.findByEmailIgnoreCase(login.trim())
            else login.takeIf { it.length <= UsernamePolicy.MAX_LENGTH }?.let(::findByUsername)
        if (user == null) {
            // Hash anyway so unknown accounts cannot be told apart by the response time.
            passwordEncoder.matches(password, dummyPasswordHash)
            return null
        }
        return user.takeIf { matches(password, it) }
    }

    /** The account signed in with username or address and password just now. */
    @Transactional
    fun markLoggedIn(userId: UUID) = userRepository.markLoggedIn(userId)

    private val dummyPasswordHash by lazy { requireNotNull(passwordEncoder.encode("moneylog-timing-equalizer")) }

    @Transactional(readOnly = true)
    fun findByUsername(username: String): User? =
        userRepository.findByUsernameIgnoreCase(username.trim())

    @Transactional(readOnly = true)
    fun findById(userId: UUID): User? = userRepository.findById(userId)

    /** The authenticated user; a missing account means its token outlived a deletion. */
    @Transactional(readOnly = true)
    fun requiredUser(userId: UUID): User =
        userRepository.findById(userId) ?: throw AuthenticatedUserMissingException()

    @Transactional(readOnly = true)
    fun profile(userId: UUID): ProfileResponse {
        val user = requiredUser(userId)
        return ProfileResponse(user.birthDate, user.gender, user.country)
    }

    @Transactional
    fun updateProfile(userId: UUID, request: UpdateProfileRequest): ProfileResponse {
        validateBirthDate(request.birthDate)
        val country = request.country?.trim()?.uppercase()?.takeIf(String::isNotEmpty)
        require(country == null || country.matches(Regex("[A-Z]{2}"))) { "Country must be a two-letter code." }
        val user = requiredUser(userId)
        userRepository.updateProfile(user.id, request.birthDate, request.gender, country)
        // The form gives all three; what it leaves empty is cleared there too.
        accountSync.changed(
            user.id,
            AccountFields(birthDate = request.birthDate, gender = request.gender, country = country),
            listOfNotNull(AccountFields.BIRTH_DATE.takeIf { request.birthDate == null }, AccountFields.COUNTRY.takeIf { country == null }),
        )
        return ProfileResponse(request.birthDate, request.gender, country)
    }

    /**
     * Renames the account after confirming its password. Returns null for a wrong password.
     * Sessions survive because tokens identify users by id; profile links with the old name break.
     * The administrator keeps the name the installation gave it.
     */
    @Transactional
    fun changeUsername(userId: UUID, newUsername: String, password: String): User? {
        val normalizedUsername = UsernamePolicy.normalizeAndValidate(newUsername)
        if (!isPasswordSizeAllowed(password)) return null
        val user = requiredUser(userId)
        require(!user.admin) { "The administrator account keeps its username." }
        if (!matches(password, user)) return null
        require(normalizedUsername != user.username) { "This is already your username." }
        val holder = userRepository.findByUsernameIgnoreCase(normalizedUsername)
        require(holder == null || holder.id == user.id) { "Username is already taken." }
        require(!peerUsernames.takenByOther(normalizedUsername, user.id)) { "Username is already taken." }
        // The claim takes the place of the old name's there.
        peerUsernames.claim(normalizedUsername, user.id)
        userRepository.updateUsername(user.id, normalizedUsername)
        accountSync.changed(user.id, AccountFields(username = normalizedUsername))
        return user.copy(username = normalizedUsername)
    }

    /** The account's address and the one it is changing to, if any. */
    @Transactional(readOnly = true)
    fun email(userId: UUID): Pair<String?, String?> {
        val user = requiredUser(userId)
        return user.email to emailVerification.pendingChange(user.id)
    }

    /**
     * Starts changing the account's address after confirming its password; the new one replaces
     * the old once its code is confirmed. Returns null for a wrong password, otherwise the new
     * address and, in development while mail is switched off, its code.
     *
     * Whether the address is another account's stays unsaid: the change then waits like any other,
     * for a code that was never sent.
     */
    @Transactional
    fun requestEmailChange(userId: UUID, newEmail: String, password: String): Pair<String, String?>? {
        val normalizedEmail = normalizeEmail(newEmail)
        if (!isPasswordSizeAllowed(password)) return null
        val user = requiredUser(userId)
        if (!matches(password, user)) return null
        require(!normalizedEmail.equals(user.email, ignoreCase = true)) { "This is already your email address." }
        require(!emailBlocks.blocked(normalizedEmail)) { BLOCKED_EMAIL }
        require(emailVerification.available()) { "The email address cannot be changed yet: this MoneyLog cannot send emails." }
        val taken = userRepository.existsByEmailIgnoreCase(normalizedEmail)
        return normalizedEmail to emailVerification.startChange(user, normalizedEmail, taken)
    }

    /** Confirms the signed-in account's new address; null when the code does not fit. */
    @Transactional
    fun confirmEmailChange(userId: UUID, code: String): User? = confirmEmailChange(requiredUser(userId), code)

    /** Confirms the new address of the account named in the email's link; null when the code does not fit. */
    @Transactional
    fun confirmEmailChange(username: String, code: String): User? =
        findByUsername(username)?.let { confirmEmailChange(it, code) }

    /** Gives up the account's change of address. */
    @Transactional
    fun cancelEmailChange(userId: UUID) = emailVerification.cancelChange(requiredUser(userId).id)

    private fun confirmEmailChange(user: User, code: String): User? {
        val newEmail = emailVerification.confirmChange(user, code) ?: return null
        // Someone may have registered the address while its code was on its way.
        require(!userRepository.existsByEmailIgnoreCase(newEmail)) { "Email is already registered." }
        // It may have been blocked since, too.
        require(!emailBlocks.blocked(newEmail)) { BLOCKED_EMAIL }
        userRepository.updateEmail(user.id, newEmail)
        accountSync.changed(user.id, AccountFields(email = newEmail))
        return user.copy(email = newEmail, emailVerified = true)
    }

    @Transactional
    fun changePassword(userId: UUID, currentPassword: String, newPassword: String): User? {
        if (!isPasswordSizeAllowed(currentPassword)) return null
        val user = requiredUser(userId)
        passwordPolicy.validate(newPassword, user.username, user.email)
        if (!matches(currentPassword, user)) return null
        require(!matches(newPassword, user)) {
            "The new password must be different from the current password."
        }
        val passwordHash = requireNotNull(passwordEncoder.encode(newPassword))
        userRepository.updatePasswordHash(user.id, passwordHash)
        accountSync.changed(user.id, AccountFields(passwordHash = passwordHash))
        return user.copy(passwordHash = passwordHash)
    }

    /**
     * Sends the unconfirmed account named by username or address another confirmation code, as its
     * owner asked for one. Whether such an account exists stays unsaid: an unknown or confirmed one
     * is no error and simply gets nothing, as does one that was sent a code within the last minute
     * or several within the hour. Returns the code only in development while mail is switched off.
     */
    @Transactional
    fun resendVerification(login: String): String? {
        val user = findByLogin(login)?.takeUnless { it.emailVerified } ?: return null
        val email = user.email ?: return null
        if (!throttle.mayMail(email)) return null
        return emailVerification.resend(user)
    }

    /**
     * Sends a code for a new password to the address of the account named by username or address.
     * Whether such an account exists stays unsaid: an unknown one is no error and simply gets
     * nothing, as does one that was sent several codes within the hour already. Returns the code
     * only in development while mail is switched off.
     */
    @Transactional
    fun requestPasswordReset(login: String): String? {
        val user = findByLogin(login) ?: return null
        val email = user.email ?: return null
        if (!throttle.mayMail(email)) return null
        return emailVerification.startPasswordReset(user)
    }

    /**
     * Gives the account named by username or address the new password when the code from its email
     * fits; null when it does not. The caller ends the account's other sessions.
     */
    @Transactional
    fun resetPassword(login: String, code: String, newPassword: String): User? {
        passwordPolicy.validate(newPassword)
        val user = findByLogin(login) ?: return null
        // Before the code is spent: a password refused now can be followed by another.
        passwordPolicy.validate(newPassword, user.username, user.email)
        if (!emailVerification.confirmPasswordReset(user, code)) return null
        val passwordHash = requireNotNull(passwordEncoder.encode(newPassword))
        userRepository.updatePasswordHash(user.id, passwordHash)
        val reset = user.copy(passwordHash = passwordHash, emailVerified = true)
        // The code from the email confirms the address, too.
        accountSync.emailConfirmed(reset.id)
        accountSync.changed(user.id, AccountFields(passwordHash = passwordHash))
        return reset
    }

    private fun findByLogin(login: String): User? {
        val trimmed = login.trim()
        if (trimmed.length > MAX_EMAIL_LENGTH) return null
        return if ('@' in trimmed) userRepository.findByEmailIgnoreCase(trimmed) else findByUsername(trimmed)
    }

    /** Deletes the account, in every app of the federation. */
    @Transactional
    fun deleteAccount(userId: UUID, password: String): Boolean {
        if (!isPasswordSizeAllowed(password)) return false
        val user = requiredUser(userId)
        require(!user.admin) { "The administrator account cannot be deleted." }
        if (!matches(password, user)) return false
        accountSync.deleting(user.id)
        userRepository.delete(user.id)
        peerUsernames.release(user.username, user.id)
        // Nobody named: the owner's choice leaves no name behind.
        activity.record(null, ActivityAction.ACCOUNT_DELETED, ActivityTarget.USER, user.id)
        return true
    }

    /** The authenticated user, who must be an administrator. */
    @Transactional(readOnly = true)
    fun requireAdmin(userId: UUID): User =
        requiredUser(userId).also { if (!it.admin) throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only administrators may do this.") }

    /** The authenticated user, who must be the administrator or a moderator. */
    @Transactional(readOnly = true)
    fun requireStaff(userId: UUID): User =
        requiredUser(userId).also {
            if (!it.staff) throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only administrators and moderators may do this.")
        }

    /** Every account with when it was created and last signed in, for the administrator and the moderators. */
    @Transactional(readOnly = true)
    fun accounts(actorId: UUID): List<ListedUser> {
        requireStaff(actorId)
        return userRepository.allListed()
    }

    /**
     * Deletes another account with everything that belongs to it. The administrator's account cannot
     * be deleted, and moderators can only delete ordinary accounts, not each other's.
     */
    @Transactional
    fun deleteAccountAsStaff(actorId: UUID, targetId: UUID) {
        val actor = requireStaff(actorId)
        val target = userRepository.findById(targetId) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "User was not found.")
        require(target.id != actor.id) { "Delete your own account in the settings." }
        require(!target.admin) { "The administrator account cannot be deleted." }
        if (!actor.admin && target.role != Role.USER) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only the administrator may delete a moderator.")
        }
        // One account in every app of the federation: it goes everywhere, or a member would bring it back.
        accountSync.deleting(target.id)
        userRepository.delete(target.id)
        peerUsernames.release(target.username, target.id)
        activity.record(actor.id, ActivityAction.ACCOUNT_DELETED, ActivityTarget.USER, target.id, target.username)
    }

    /** The language chosen in MoneyLog; only those MoneyLog speaks. */
    @Transactional
    fun changeLanguage(userId: UUID, language: String) {
        if (language !in languages()) throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown language.")
        val user = requiredUser(userId)
        if (user.language == language) return
        userRepository.updateLanguage(user.id, language)
        accountSync.changed(user.id, AccountFields(language = language))
    }

    /** Makes an account a moderator or an ordinary account again; only the administrator may. */
    @Transactional
    fun changeRole(actorId: UUID, targetId: UUID, role: Role): User {
        val actor = requireAdmin(actorId)
        val target = userRepository.findById(targetId) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "User was not found.")
        require(role != Role.ADMIN && !target.admin) { "There is one administrator; its role stays." }
        userRepository.updateRole(target.id, role)
        activity.record(actor.id, ActivityAction.ROLE_CHANGED, ActivityTarget.USER, target.id, target.username, role.name)
        return target.copy(role = role)
    }

    /**
     * Gives the built-in administrator its first password and its email address, which sets MoneyLog
     * up. Fails when that already happened, so the page cannot be used to take the account over
     * later. Like a new account, the administrator signs in once the address is confirmed, unless
     * [emailConfirmed] says so already; returns the code in development while mail is switched off.
     */
    @Transactional
    fun completeSetup(password: String, email: String, emailConfirmed: Boolean = false): Pair<User, String?> {
        val normalizedEmail = normalizeEmail(email)
        passwordPolicy.validate(password, email = normalizedEmail)
        require(!userRepository.existsByEmailIgnoreCase(normalizedEmail)) { "Email is already registered." }
        val admin = userRepository.setUpAdmin(requireNotNull(passwordEncoder.encode(password)), normalizedEmail, emailConfirmed)
            ?: throw ResponseStatusException(HttpStatus.CONFLICT, "MoneyLog is already set up.")
        return admin to (if (emailConfirmed) null else emailVerification.start(admin))
    }

    /** Held by an account here or, as one name belongs to the same person in every app, by one of a member's. */
    private fun usernameTaken(username: String) =
        userRepository.existsByUsernameIgnoreCase(username) || peerUsernames.takenByOther(username, null)

    // The built-in administrator has no password until MoneyLog is set up; then nothing matches.
    private fun matches(password: String, user: User) = user.passwordHash?.let { passwordEncoder.matches(password, it) } ?: false

    private fun normalizeEmail(email: String): String =
        email.trim().lowercase().also {
            require(it.length <= MAX_EMAIL_LENGTH && EMAIL.matches(it)) { "Email must be valid." }
        }

    private fun isPasswordSizeAllowed(password: String) = passwordPolicy.sizeAllowed(password)

    private fun validateBirthDate(birthDate: LocalDate?) {
        require(birthDate == null || !birthDate.isAfter(LocalDate.now())) {
            "Birth date must not be in the future."
        }
        require(birthDate == null || birthDate.year >= LocalDate.now().year - 150) {
            "Age must not exceed 150 years."
        }
    }

    private companion object {
        const val MAX_EMAIL_LENGTH = 255
        const val MINIMUM_AGE = 13L
        const val BLOCKED_EMAIL = "This email address cannot be used."
        val EMAIL = Regex("\\A[^\\s@]{1,64}@[^\\s@.]+(?:\\.[^\\s@.]+)+\\z")
    }
}
