package it.pieper.moneylog.config

import it.pieper.moneylog.auth.application.AuthenticatedUserMissingException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** Application-wide error mapping. */
@RestControllerAdvice
class ApiExceptionHandler {
    @ExceptionHandler(AuthenticatedUserMissingException::class)
    fun userMissing(exception: AuthenticatedUserMissingException): ResponseEntity<Map<String, String>> =
        ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("error" to exception.message.orEmpty()))

    @ExceptionHandler(IllegalArgumentException::class)
    fun invalidInput(exception: IllegalArgumentException): ResponseEntity<Map<String, String>> =
        ResponseEntity.badRequest().body(mapOf("error" to (exception.userMessage() ?: "Invalid request.")))
}

/**
 * The message when MoneyLog wrote it for whoever sent the request, as `require` does; null when a
 * library threw, e.g. for a value that is no number or none of an enum's, whose message names
 * classes and is nobody's to read.
 */
fun IllegalArgumentException.userMessage(): String? =
    message?.takeIf { stackTrace.firstOrNull()?.className?.startsWith("it.pieper.moneylog.") == true }
