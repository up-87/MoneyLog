package it.pieper.moneylog.peer

import it.pieper.loglib.federation.PeerInbox
import it.pieper.loglib.federation.PeerUsernames
import it.pieper.loglib.federation.SessionCheck
import it.pieper.loglib.federation.VerifiedSession
import it.pieper.loglib.peer.ClaimAnswer
import it.pieper.loglib.peer.PeerEventBatch
import it.pieper.loglib.peer.PeerResults
import it.pieper.loglib.peer.PeerTermsVersion
import it.pieper.loglib.peer.PeerUsername
import it.pieper.loglib.peer.UsernameClaim
import it.pieper.moneylog.legal.TermsService
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** What the members ask of this app, on the internal port only and signed (PeerPortGuard), which names the [sender]. */
@RestController
@RequestMapping("/peer")
class PeerController(
    private val inbox: PeerInbox,
    private val usernames: PeerUsernames,
    private val terms: TermsService,
    private val singleSignOn: SingleSignOnService,
) {
    /** Every version of the terms here, with its texts. */
    @GetMapping("/terms")
    fun terms(): List<PeerTermsVersion> = terms.asPeerVersions()

    @GetMapping("/ping")
    fun ping(): ResponseEntity<Void> = ResponseEntity.noContent().build()

    /** The member's changes, in order; the answers say which were taken. */
    @PostMapping("/events")
    fun events(@RequestAttribute(PeerPortGuard.SENDER) sender: String, @RequestBody batch: PeerEventBatch): PeerResults =
        PeerResults(inbox.take(sender, batch))

    /** Whether a name may go to an account of the member; granted, this app holds it for that account. */
    @PostMapping("/usernames/claim")
    fun claim(@RequestAttribute(PeerPortGuard.SENDER) sender: String, @RequestBody claim: UsernameClaim): ClaimAnswer =
        ClaimAnswer(usernames.grant(sender, claim.username, claim.accountId))

    /** The session a token issued here opens, for a member signing its browser in; 404 while there is none. */
    @PostMapping("/sessions/verify")
    fun verifySession(@RequestBody check: SessionCheck): ResponseEntity<VerifiedSession> =
        singleSignOn.verify(check.secret)?.let { ResponseEntity.ok(it) } ?: ResponseEntity.notFound().build()

    /** Every name an account here holds. */
    @GetMapping("/usernames")
    fun usernames(): List<PeerUsername> = usernames.own()
}
