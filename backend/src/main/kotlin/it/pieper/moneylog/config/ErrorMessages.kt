package it.pieper.moneylog.config

import it.pieper.moneylog.ENGLISH
import it.pieper.moneylog.languages
import it.pieper.moneylog.auth.api.EmailVerificationResponse
import it.pieper.moneylog.translations.TranslationFiles
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.core.MethodParameter
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageConverter
import org.springframework.http.server.ServerHttpRequest
import org.springframework.http.server.ServerHttpResponse
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice
import java.util.Locale

/**
 * Translates the backend's English messages. The English text is the key, so messages stay
 * readable in code; `i18n/errors.<language>.json` maps each template to its translation, where
 * `{0}`, `{1}`, … stand for the values interpolated into the message (names, limits, …).
 */
@Component
class ErrorMessages {
    private val translations = TranslationFiles.reloaded {
        supportedLanguages().associateWith { language ->
            val entries = TranslationFiles.json("i18n/errors.$language.json")?.properties().orEmpty()
                .map { (english, translated) -> english to translated.stringValue() }
                .filter { (_, translated) -> translated.isNotBlank() }
            // Exact texts first, then templates with the most fixed text, so "{0} failed." never
            // swallows "Password update failed.".
            entries.map { (english, translated) ->
                Translation(pattern(english), translated, PLACEHOLDER.containsMatchIn(english), PLACEHOLDER.replace(english, "").length)
            }.sortedWith(compareBy<Translation> { it.hasPlaceholders }.thenByDescending { it.literalLength })
        }
    }

    fun translate(message: String, locale: Locale = LocaleContextHolder.getLocale()): String {
        val candidates = translations()[locale.language] ?: return message
        for (translation in candidates) {
            val match = translation.pattern.matchEntire(message) ?: continue
            return match.groupValues.drop(1).foldIndexed(translation.text) { index, text, value ->
                text.replace("{$index}", value)
            }
        }
        return message
    }

    private fun pattern(template: String): Regex =
        Regex(
            template.split(PLACEHOLDER).joinToString("(.+?)") { Regex.escape(it) },
            RegexOption.DOT_MATCHES_ALL,
        )

    private data class Translation(
        val pattern: Regex,
        val text: String,
        val hasPlaceholders: Boolean,
        val literalLength: Int,
    )

    companion object {
        /** English is the key, so every other language MoneyLog speaks has its file. */
        fun supportedLanguages() = languages() - ENGLISH
        private val PLACEHOLDER = Regex("\\{\\d+}")
    }
}

/**
 * Every error leaves the API as `{"error": "…"}`, from exception handlers as well as controllers;
 * this translates them, and the message of an email confirmation, into the
 * request's `Accept-Language` just before the response is written.
 */
@RestControllerAdvice
class ErrorMessageTranslation(private val messages: ErrorMessages) : ResponseBodyAdvice<Any> {
    override fun supports(returnType: MethodParameter, converterType: Class<out HttpMessageConverter<*>>) = true

    override fun beforeBodyWrite(
        body: Any?,
        returnType: MethodParameter,
        selectedContentType: MediaType,
        selectedConverterType: Class<out HttpMessageConverter<*>>,
        request: ServerHttpRequest,
        response: ServerHttpResponse,
    ): Any? = when (body) {
        is Map<*, *> -> (body["error"] as? String)?.let { body + ("error" to messages.translate(it)) } ?: body
        is EmailVerificationResponse -> body.copy(error = body.error?.let { messages.translate(it) })
        else -> body
    }

    /** Without this, Spring answers with a bare reason phrase and drops the message. */
    @ExceptionHandler(ResponseStatusException::class)
    fun statusError(exception: ResponseStatusException): ResponseEntity<Map<String, String>> {
        val status = HttpStatus.valueOf(exception.statusCode.value())
        return ResponseEntity.status(status).body(mapOf("error" to (exception.reason ?: status.reasonPhrase)))
    }
}
