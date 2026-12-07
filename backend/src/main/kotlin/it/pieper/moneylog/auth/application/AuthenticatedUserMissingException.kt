package it.pieper.moneylog.auth.application

/**
 * The access token is still valid, but its account was deleted in the meantime. Answered with
 * 401 so the client ends the session instead of showing a server error.
 */
class AuthenticatedUserMissingException : RuntimeException("Your account no longer exists. Please sign in again.")
