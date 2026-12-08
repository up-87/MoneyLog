package it.pieper.moneylog.auth.api

import it.pieper.moneylog.auth.application.EmailVerificationService
import it.pieper.moneylog.auth.application.SetupService
import it.pieper.moneylog.auth.application.TokenService
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.User
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PutMapping
import it.pieper.moneylog.auth.application.AuthenticatedUserMissingException
import it.pieper.moneylog.auth.security.AccountThrottle
import it.pieper.moneylog.auth.security.userId
import it.pieper.moneylog.config.userMessage
import it.pieper.moneylog.peer.SingleSignOnService
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping
class AuthController(
    private val userStore: UserStore,
    private val tokenService: TokenService,
    private val authCookieService: AuthCookieService,
    private val emailVerification: EmailVerificationService,
    private val setup: SetupService,
    private val throttle: AccountThrottle,
    private val devices: TrustedDevices,
    private val singleSignOn: SingleSignOnService,
) {
    /** Creates the account; it signs in only after its email address was confirmed. */
    @PostMapping("/auth/register")
    fun register(@RequestBody request: RegisterRequest): ResponseEntity<Any> =
        runCatching {
            val account = userStore.register(
                request.username, request.email, request.password, request.birthDate, request.acceptedTerms, request.gender,
            )
            ResponseEntity.status(HttpStatus.CREATED).body<Any>(EmailVerificationResponse(account.username, account.email, account.code))
        }.fold(
            onSuccess = { it },
            onFailure = {
                val message = it.said("Registration failed.")
                ResponseEntity.badRequest().body(mapOf("error" to message))
            },
        )

    @PostMapping("/auth/login")
    fun login(@RequestBody request: LoginRequest, http: HttpServletRequest): ResponseEntity<Any> {
        // Also for the right password, and for names no account has: neither can be told from the answer.
        // A browser the account signed in with before is let through, so its owner is not locked out by others.
        if (throttle.loginBlocked(request.username) && !devices.recognizes(http, request.username)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(mapOf("error" to "Too many failed sign-in attempts. Please try again later."))
        }
        val user = userStore.authenticate(request.username, request.password)
        if (user == null) {
            throttle.loginFailed(request.username)
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("error" to "Invalid username, email or password."))
        }
        throttle.loginSucceeded(request.username)
        if (!user.emailVerified) {
            // The right password proves the account is theirs: a new code goes out, unless the last one is still good for a while.
            // An email that cannot be sent right now does not change the answer: the address still waits.
            val code = runCatching { emailVerification.start(user) }.getOrNull()
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
                EmailVerificationResponse(user.username, user.email.orEmpty(), code, "Please confirm your email address first."),
            )
        }

        userStore.markLoggedIn(user.id)
        return signedIn(user)
    }

    /** Confirms the email address with the code from the email and signs the account in. */
    @PostMapping("/auth/verify-email")
    fun verifyEmail(@RequestBody request: VerifyEmailRequest): ResponseEntity<Any> {
        val user = emailVerification.confirm(request.username, request.code)
            ?: return ResponseEntity.badRequest().body(mapOf("error" to "The confirmation code is invalid or has expired."))
        return signedIn(user)
    }

    /** Sends an unconfirmed account another code when asked to; the answer is the same whether the account exists or not. */
    @PostMapping("/auth/verify-email/resend")
    fun resendVerification(@RequestBody request: ResendVerificationRequest): ResponseEntity<ResendVerificationResponse> =
        ResponseEntity.accepted().body(ResendVerificationResponse(userStore.resendVerification(request.username)))

    /** Sends a code for a new password; the answer is the same whether the account exists or not. */
    @PostMapping("/auth/password-reset")
    fun requestPasswordReset(@RequestBody request: PasswordResetRequest): ResponseEntity<PasswordResetResponse> =
        ResponseEntity.accepted().body(PasswordResetResponse(userStore.requestPasswordReset(request.username)))

    /** Sets the new password with the code from the email, ends every other session and signs in. */
    @PostMapping("/auth/password-reset/confirm")
    fun confirmPasswordReset(@RequestBody request: ConfirmPasswordResetRequest): ResponseEntity<Any> {
        val user = try {
            userStore.resetPassword(request.username, request.code, request.password)
        } catch (invalid: IllegalArgumentException) {
            return ResponseEntity.badRequest().body(mapOf("error" to invalid.said("Password update failed.")))
        } ?: return ResponseEntity.badRequest().body(mapOf("error" to "The confirmation code is invalid or has expired."))
        return signedIn(endAllSessions(user))
    }

    @PostMapping("/auth/refresh")
    fun refresh(request: HttpServletRequest): ResponseEntity<Any> {
        // A rejected refresh must not clear the cookie: when two tabs race, the loser's stale token
        // is rejected after the winner already received a rotated cookie, and clearing would delete it.
        val session = authCookieService.refreshToken(request)?.let(tokenService::consumeRefreshToken)
        if (session != null) {
            val user = userStore.findById(session.userId) ?: return invalidRefreshToken()
            return signedIn(user, session.familyId)
        }
        // No session of its own: one of the federation, opened in another app, gives it one.
        val shared = singleSignOn.session(request) ?: return invalidRefreshToken()
        val user = userStore.findById(shared.accountId) ?: return invalidRefreshToken()
        return signedIn(user, shared.sessionId)
    }

    @PostMapping("/auth/logout")
    fun logout(request: HttpServletRequest): ResponseEntity<Void> {
        val ended = authCookieService.refreshToken(request)?.let(tokenService::revokeRefreshToken)
        // Signing out here signs out of every app of the federation.
        val shared = singleSignOn.signOut(ended?.familyId, ended?.userId)
        return ResponseEntity.noContent()
            .header(HttpHeaders.SET_COOKIE, *listOfNotNull(authCookieService.clear(), shared).map { it.toString() }.toTypedArray())
            .build()
    }

    @GetMapping("/auth/csrf")
    fun csrf(csrfToken: CsrfToken): CsrfResponse =
        CsrfResponse(csrfToken.token, csrfToken.headerName)

    /** The current user's name; the frontend loads it after every sign-in, refresh and rename. */
    @GetMapping("/api/hello")
    fun hello(@AuthenticationPrincipal jwt: Jwt): HelloResponse {
        val user = userStore.requiredUser(jwt.userId())
        return HelloResponse(message = "Hello world", username = user.username, admin = user.admin, role = user.role)
    }

    /** Whether MoneyLog still waits for its administrator's first password; nothing else works until then. */
    @GetMapping("/public/setup")
    fun setupStatus(): SetupStatusResponse = SetupStatusResponse(setup.setupRequired())

    /**
     * Sets the administrator's first password and email address; like a new account, it signs in
     * once `/auth/verify-email` confirmed the address. An installation that cannot send emails yet
     * signs the administrator in at once, to set that up.
     */
    @PostMapping("/auth/setup")
    fun completeSetup(@RequestBody request: SetupRequest): ResponseEntity<Any> =
        runCatching { setup.completeSetup(request.password, request.email) }.fold(
            onSuccess = { (admin, code) ->
                if (admin.emailVerified) signedIn(admin, status = HttpStatus.CREATED)
                else ResponseEntity.status(HttpStatus.CREATED).body<Any>(EmailVerificationResponse(admin.username, admin.email.orEmpty(), code))
            },
            onFailure = {
                if (it is ResponseStatusException) throw it
                ResponseEntity.badRequest().body(mapOf("error" to it.said("Setup failed.")))
            },
        )

    /**
     * Changes the password and ends every other session: whoever changes it because someone else
     * knows it must not have to think of that. This browser stays signed in with new tokens.
     */
    @PostMapping("/api/password")
    fun changePassword(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestBody request: ChangePasswordRequest,
    ): ResponseEntity<Any> = runCatching {
        val user = userStore.changePassword(jwt.userId(), request.currentPassword, request.newPassword)
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(mapOf("error" to "The current password is incorrect."))

        signedIn(endAllSessions(user))
    }.getOrElse {
        if (it is AuthenticatedUserMissingException) throw it
        ResponseEntity.badRequest().body(mapOf("error" to it.said("Password update failed.")))
    }

    @PutMapping("/api/account/username")
    fun changeUsername(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestBody request: ChangeUsernameRequest,
    ): ResponseEntity<Any> = runCatching {
        val user = userStore.changeUsername(jwt.userId(), request.username, request.password)
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("error" to "The password is incorrect."))
        ResponseEntity.ok<Any>(UsernameResponse(user.username))
    }.getOrElse {
        when (it) {
            is AuthenticatedUserMissingException -> throw it
            // Two renames racing for the same name end at the unique constraint.
            is DataIntegrityViolationException ->
                ResponseEntity.badRequest().body(mapOf("error" to "Username is already taken."))
            else -> ResponseEntity.badRequest().body(mapOf("error" to it.said("Username update failed.")))
        }
    }

    @GetMapping("/api/account/email")
    fun email(@AuthenticationPrincipal jwt: Jwt): EmailResponse =
        userStore.email(jwt.userId()).let { (email, pending) -> EmailResponse(email, pending) }

    /** Starts changing the address; the old one stays until the code sent to the new one is confirmed. */
    @PutMapping("/api/account/email")
    fun changeEmail(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestBody request: ChangeEmailRequest,
    ): ResponseEntity<Any> = runCatching {
        val (pending, code) = userStore.requestEmailChange(jwt.userId(), request.email, request.password)
            ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("error" to "The password is incorrect."))
        ResponseEntity.ok<Any>(EmailResponse(userStore.requiredUser(jwt.userId()).email, pending, code))
    }.getOrElse {
        if (it is AuthenticatedUserMissingException) throw it
        ResponseEntity.badRequest().body(mapOf("error" to it.said("Email update failed.")))
    }

    /** Confirms the new address with the code typed in the settings. */
    @PostMapping("/api/account/email/confirmation")
    fun confirmEmailChange(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestBody request: ConfirmEmailChangeRequest,
    ): ResponseEntity<Any> = emailChanged { userStore.confirmEmailChange(jwt.userId(), request.code) }

    @DeleteMapping("/api/account/email/pending")
    fun cancelEmailChange(@AuthenticationPrincipal jwt: Jwt): EmailResponse {
        userStore.cancelEmailChange(jwt.userId())
        return EmailResponse(userStore.requiredUser(jwt.userId()).email)
    }

    /** Confirms the new address with the link from its email, signed in or not; it signs nobody in. */
    @PostMapping("/auth/confirm-email")
    fun confirmEmailLink(@RequestBody request: ConfirmEmailLinkRequest): ResponseEntity<Any> =
        emailChanged { userStore.confirmEmailChange(request.username, request.code) }

    private fun emailChanged(confirm: () -> User?): ResponseEntity<Any> = runCatching {
        val user = confirm()
            ?: return ResponseEntity.badRequest().body(mapOf("error" to "The confirmation code is invalid or has expired."))
        ResponseEntity.ok<Any>(EmailResponse(user.email))
    }.getOrElse {
        if (it is AuthenticatedUserMissingException) throw it
        // Two accounts confirming the same address at once end at the unique constraint.
        val message = if (it is DataIntegrityViolationException) "Email is already registered." else it.said("Email update failed.")
        ResponseEntity.badRequest().body(mapOf("error" to message))
    }

    /** The language chosen in MoneyLog, so that emails from others arrive in it. */
    @PutMapping("/api/account/language")
    fun changeLanguage(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: ChangeLanguageRequest): ResponseEntity<Void> {
        userStore.changeLanguage(jwt.userId(), request.language)
        return ResponseEntity.noContent().build()
    }

    @DeleteMapping("/api/account")
    fun deleteAccount(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestBody request: DeleteAccountRequest,
    ): ResponseEntity<Any> {
        val deleted = try {
            userStore.deleteAccount(jwt.userId(), request.password)
        } catch (refused: IllegalArgumentException) {
            return ResponseEntity.badRequest().body(mapOf("error" to refused.said("The account could not be deleted.")))
        }
        if (!deleted) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("error" to "The password is incorrect."))
        }
        return ResponseEntity.noContent()
            .header(HttpHeaders.SET_COOKIE, authCookieService.clear().toString(), devices.clear().toString())
            .build()
    }

    /** Signs [user] in: new tokens, and this browser is one the account signed in with. */
    /**
     * Tokens for [user] in the session [familyId] continues; without one, a new session, which the
     * other apps of the federation under the same domain take up as well.
     */
    private fun signedIn(
        user: User,
        familyId: UUID? = null,
        status: HttpStatus = HttpStatus.OK,
    ): ResponseEntity<Any> {
        val (family, shared) = familyId?.let { it to null } ?: singleSignOn.signIn(user.id)
        val tokens = tokenService.issueTokens(user, family)
        val cookies = listOfNotNull(authCookieService.create(tokens.refreshToken), devices.cookie(user), shared)
        return ResponseEntity.status(status)
            .header(HttpHeaders.SET_COOKIE, *cookies.map { it.toString() }.toTypedArray())
            .body(tokens.response)
    }

    /** Ends every session of [user], here and those of the federation it opened; the user for the tokens of the session that stays. */
    private fun endAllSessions(user: User): User {
        singleSignOn.endAll(user.id)
        return tokenService.revokeAllSessions(user)
    }

    // What MoneyLog refused in its own words; anything else failed in a way that is nobody's to read,
    // but the operator's to find: it goes to the log.
    private fun Throwable.said(otherwise: String): String =
        (this as? IllegalArgumentException)?.userMessage() ?: otherwise.also { log.warn(it, this) }

    private fun invalidRefreshToken(): ResponseEntity<Any> =
        ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(mapOf("error" to "Invalid refresh token."))

    private companion object {
        val log = LoggerFactory.getLogger(AuthController::class.java)
    }
}
