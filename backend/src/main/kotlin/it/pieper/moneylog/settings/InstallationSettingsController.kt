package it.pieper.moneylog.settings

import it.pieper.moneylog.Texts
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.security.userId
import org.springframework.http.HttpStatus
import org.springframework.mail.MailException
import org.springframework.mail.SimpleMailMessage
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/**
 * Sending emails, which only the administrator sets up. The password goes in and never comes out:
 * a stolen session or a script in the page reads none of it.
 */
@RestController
@RequestMapping("/api/admin/settings")
class InstallationSettingsController(
    private val settings: InstallationSettings,
    private val users: UserStore,
) {
    @GetMapping("/mail")
    fun mail(@AuthenticationPrincipal jwt: Jwt): MailSettings {
        users.requireAdmin(jwt.userId())
        return settings.mail().withoutSecrets()
    }

    @PutMapping("/mail")
    fun updateMail(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: MailSettings): MailSettings {
        users.requireAdmin(jwt.userId())
        return settings.updateMail(request).withoutSecrets()
    }

    /** Sends a test email to the administrator with the settings as entered, saved or not. */
    @PostMapping("/mail/test")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun testMail(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: MailSettings) {
        val admin = users.requireAdmin(jwt.userId())
        val checked = settings.checkedMail(request.keepingSecrets(settings.mail()))
        if (checked.host.isEmpty() || checked.from.isEmpty()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Sending emails needs a mail server and a sender address.")
        }
        val message = SimpleMailMessage().apply {
            from = checked.sender()
            setTo(requireNotNull(admin.email))
            subject = Texts.get("mail.test.subject", admin.language)
            text = Texts.get("mail.test.text", admin.language)
        }
        try {
            settings.mailSender(checked).send(message)
        } catch (failure: MailException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "The test email could not be sent: ${failure.mostSpecificCause.message ?: failure.message}")
        }
    }
}
