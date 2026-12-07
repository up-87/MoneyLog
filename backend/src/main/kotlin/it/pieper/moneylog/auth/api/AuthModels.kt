package it.pieper.moneylog.auth.api

import it.pieper.moneylog.Gender
import it.pieper.moneylog.auth.persistence.Role
import java.time.LocalDate

data class RegisterRequest(
    val username: String,
    val email: String,
    val password: String,
    val birthDate: LocalDate? = null,
    val gender: Gender = Gender.UNSPECIFIED,
    /** Whether the terms of service were read and agreed to; without this there is no account. */
    val acceptedTerms: Boolean = false,
)

/**
 * An account that waits for its email address to be confirmed, after registering or when signing
 * in before confirming. [verificationCode] is only filled in development while mail is switched off, so the page
 * can show the code that would have been sent.
 */
data class EmailVerificationResponse(
    val username: String,
    val email: String,
    val verificationCode: String?,
    val error: String? = null,
    val emailVerificationRequired: Boolean = true,
)

data class VerifyEmailRequest(
    /** The username or the email address. */
    val username: String,
    val code: String,
)

data class LoginRequest(
    /** The username or the email address. */
    val username: String,
    val password: String,
)

data class ChangePasswordRequest(
    val currentPassword: String,
    val newPassword: String,
)

/** Deletes the account in every app of the federation. */
data class DeleteAccountRequest(val password: String)

data class ChangeUsernameRequest(
    val username: String,
    val password: String,
)

data class ChangeLanguageRequest(val language: String)

data class UsernameResponse(val username: String)

data class ChangeEmailRequest(
    val email: String,
    val password: String,
)

data class ConfirmEmailChangeRequest(val code: String)

/** The new address from the link in its email, which names the account. */
data class ConfirmEmailLinkRequest(
    val username: String,
    val code: String,
)

/**
 * The account's address and [pendingEmail], the one it is changing to until that is confirmed.
 * [verificationCode] is only filled right after asking for the change, in development while mail is switched off.
 */
data class EmailResponse(
    val email: String?,
    val pendingEmail: String? = null,
    val verificationCode: String? = null,
)

data class AuthResponse(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val expiresIn: Long,
)

data class CsrfResponse(
    val token: String,
    val headerName: String,
)

data class HelloResponse(
    val message: String,
    val username: String,
    /** Whether the account is the administrator. */
    val admin: Boolean = false,
    /** What the account may do: moderators and the administrator maintain lists and accounts. */
    val role: Role = Role.USER,
)

data class SetupStatusResponse(val setupRequired: Boolean)

/** The built-in administrator's first password and its email address, confirmed afterwards like a new account's. */
data class SetupRequest(val password: String, val email: String)

data class ResendVerificationRequest(
    /** The username or the email address. */
    val username: String,
)

/**
 * Another confirmation code was asked for; whether one went out stays unsaid. [verificationCode] is
 * only filled in development while mail is switched off, so the page can show the new code.
 */
data class ResendVerificationResponse(val verificationCode: String? = null)

data class PasswordResetRequest(
    /** The username or the email address. */
    val username: String,
)

/**
 * A reset was asked for; whether the account exists stays unsaid. [verificationCode] is only filled
 * in development while mail is switched off, so the page can show the code that would have been sent.
 */
data class PasswordResetResponse(val verificationCode: String? = null)

/** The new password with the code from the email; [username] may also be the email address. */
data class ConfirmPasswordResetRequest(
    val username: String,
    val code: String,
    val password: String,
)
