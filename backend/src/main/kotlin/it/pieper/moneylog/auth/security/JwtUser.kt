package it.pieper.moneylog.auth.security

import org.springframework.security.oauth2.jwt.Jwt
import java.util.UUID

/**
 * The authenticated user's id. Access tokens carry it as their subject, so renaming a user keeps
 * every session valid. [TokenUserValidator] has already checked that the user exists.
 */
fun Jwt.userId(): UUID = UUID.fromString(subject ?: error("Authenticated token has no subject."))
