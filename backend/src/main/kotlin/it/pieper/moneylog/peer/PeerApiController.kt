package it.pieper.moneylog.peer

import it.pieper.loglib.federation.AccountLinks
import it.pieper.loglib.federation.LinkStatus
import it.pieper.loglib.federation.PeerTerms
import it.pieper.moneylog.auth.security.userId
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/** A member of the federation as the pages show it: its name, where it is, and where its terms are. */
data class PublicMember(val name: String, val url: String, val termsUrl: String, val privacyUrl: String)

/**
 * The federation as the registration form sees it. [peerName], [termsUrl] and [privacyUrl] are those
 * of the first member, as LogLib's pages read them; [members] names them all. [sharedTerms] while all
 * have the same terms in force, so that one tick covers every app.
 */
data class PublicPeerResponse(
    val enabled: Boolean,
    val peerName: String? = null,
    val termsUrl: String? = null,
    val privacyUrl: String? = null,
    val sharedTerms: Boolean = false,
    val members: List<PublicMember> = emptyList(),
)

/** An app the account is kept in, and how far it has come there; [status] is null until it was sent. */
data class AccountMember(val name: String, val url: String, val status: LinkStatus?)

data class PeerAccountResponse(val enabled: Boolean, val members: List<AccountMember> = emptyList())

@RestController
class PeerApiController(
    private val properties: FederationProperties,
    private val links: AccountLinks,
    private val peerTerms: PeerTerms,
) {
    @GetMapping("/public/peer")
    fun publicPeer(): PublicPeerResponse {
        if (!properties.enabled) return PublicPeerResponse(false)
        val members = properties.active.map {
            val base = it.publicUrl.trimEnd('/')
            PublicMember(it.name, base, "$base/nutzungsbedingungen", "$base/impressum")
        }
        val first = members.first()
        return PublicPeerResponse(true, first.name, first.termsUrl, first.privacyUrl, peerTerms.shared(), members)
    }

    /** The apps the account is kept in besides this one. */
    @GetMapping("/api/peer")
    fun account(@AuthenticationPrincipal jwt: Jwt): PeerAccountResponse {
        val kept = links.all(jwt.userId()).associateBy { it.member }
        return PeerAccountResponse(
            properties.enabled,
            properties.active.map { AccountMember(it.name, it.publicUrl.trimEnd('/'), kept[it.name]?.status) },
        )
    }
}
