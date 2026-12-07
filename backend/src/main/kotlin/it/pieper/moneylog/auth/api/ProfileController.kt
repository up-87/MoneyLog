package it.pieper.moneylog.auth.api

import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.security.userId
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/profile")
class ProfileController(
    private val users: UserStore,
) {
    @GetMapping
    fun get(@AuthenticationPrincipal jwt: Jwt): ProfileResponse =
        users.profile(jwt.userId())

    @PutMapping
    fun update(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestBody request: UpdateProfileRequest,
    ): ProfileResponse = users.updateProfile(jwt.userId(), request)
}
