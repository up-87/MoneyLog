package it.pieper.moneylog.moderation

import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.security.userId
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
class EmailBlockController(private val blocks: EmailBlocks, private val userStore: UserStore) {
    @GetMapping("/api/admin/email-blocks")
    fun list(@AuthenticationPrincipal jwt: Jwt): List<EmailBlockResponse> {
        userStore.requireStaff(jwt.userId())
        return blocks.list()
    }

    @PostMapping("/api/admin/email-blocks")
    @ResponseStatus(HttpStatus.CREATED)
    fun add(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: EmailBlockRequest): EmailBlockResponse =
        blocks.add(userStore.requireStaff(jwt.userId()).id, request)

    @PutMapping("/api/admin/email-blocks/{id}")
    fun update(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: EmailBlockRequest): EmailBlockResponse =
        blocks.update(userStore.requireStaff(jwt.userId()).id, id, request)

    @DeleteMapping("/api/admin/email-blocks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) =
        blocks.remove(userStore.requireStaff(jwt.userId()).id, id)
}
