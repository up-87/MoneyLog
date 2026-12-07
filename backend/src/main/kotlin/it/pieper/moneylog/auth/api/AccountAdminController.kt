package it.pieper.moneylog.auth.api

import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.persistence.ListedUser
import it.pieper.moneylog.auth.persistence.Role
import it.pieper.moneylog.auth.security.userId
import it.pieper.moneylog.legal.AccountTerms
import it.pieper.moneylog.legal.AccountTermsState
import it.pieper.moneylog.legal.TermsService
import it.pieper.moneylog.moderation.AccountModeration
import it.pieper.moneylog.moderation.DeleteAccountAsStaffRequest
import it.pieper.moneylog.moderation.ModerationOutcome
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import java.time.OffsetDateTime
import java.util.UUID

/**
 * An account as the administrator and the moderators see it: who it is, not what it holds, when it
 * last signed in with its password, and where it stands with the terms of service.
 */
data class AccountResponse(
    val id: UUID,
    val username: String,
    val email: String?,
    val role: Role,
    val emailVerified: Boolean,
    val createdAt: OffsetDateTime,
    val lastLoginAt: OffsetDateTime?,
    val terms: AccountTerms,
)

data class ChangeRoleRequest(val role: Role)

/** The accounts of MoneyLog for its administrator and moderators. */
@RestController
class AccountAdminController(
    private val users: UserStore,
    private val moderation: AccountModeration,
    private val terms: TermsService,
) {
    @GetMapping("/api/admin/users")
    fun accounts(@AuthenticationPrincipal jwt: Jwt): List<AccountResponse> {
        val accounts = users.accounts(jwt.userId())
        val states = terms.accountStates()
        return accounts.map { it.response(states) }
    }

    /** Deletes the account; optionally emails its owner and blocks the address. */
    @DeleteMapping("/api/admin/users/{id}")
    fun delete(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable id: UUID,
        @RequestBody(required = false) request: DeleteAccountAsStaffRequest?,
    ): ModerationOutcome = moderation.deleteAccount(jwt.userId(), id, request ?: DeleteAccountAsStaffRequest())

    @PutMapping("/api/admin/users/{id}/role")
    fun changeRole(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: ChangeRoleRequest): AccountResponse {
        users.changeRole(jwt.userId(), id, request.role)
        return users.accounts(jwt.userId()).first { it.user.id == id }.response(terms.accountStates())
    }

    private fun ListedUser.response(states: Map<UUID, AccountTerms>) = AccountResponse(
        user.id,
        user.username,
        user.email,
        user.role,
        user.emailVerified,
        createdAt,
        lastLoginAt,
        states[user.id] ?: AccountTerms(AccountTermsState.CURRENT, null),
    )
}
