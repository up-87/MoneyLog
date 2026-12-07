package it.pieper.moneylog.translations

import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.auth.security.userId
import org.springframework.http.CacheControl
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@RestController
class TranslationController(private val translations: TranslationService, private val users: UserStore) {
    /** The languages to choose from, for everyone, also before signing in. */
    @GetMapping("/public/translations")
    fun languages(): List<TranslationLanguage> = translations.languages()

    /** The texts of the pages in [language]; a text it lacks is English, which the page has itself. */
    @GetMapping("/public/translations/{language}")
    fun pageTexts(@PathVariable language: String): ResponseEntity<ByteArray> {
        val texts = translations.pageTexts(language) ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).contentType(MediaType.APPLICATION_JSON).body(texts)
    }

    /** The texts in [language] only some pages need, e.g. `termsAcceptance` for accepting the terms. */
    @GetMapping("/public/translations/{language}/texts/{part}")
    fun pageTexts(@PathVariable language: String, @PathVariable part: String): ResponseEntity<ByteArray> {
        val texts = translations.pageTexts(language, part) ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).contentType(MediaType.APPLICATION_JSON).body(texts)
    }

    /** The Markdown text of a page, e.g. `help`, in [language], for the page to show; 404 where there is none. */
    @GetMapping("/public/translations/{language}/pages/{page}")
    fun page(@PathVariable language: String, @PathVariable page: String): ResponseEntity<String> {
        val text = translations.page(language, page) ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).contentType(MediaType.parseMediaType("text/markdown;charset=UTF-8")).body(text)
    }

    /** A language's flag laid in the translations folder; an image only, never a page of its own. */
    @GetMapping("/public/translations/{language}/flag")
    fun flag(@PathVariable language: String): ResponseEntity<ByteArray> {
        val flag = translations.flag(language) ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok()
            .contentType(MediaType.valueOf("image/svg+xml"))
            .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; sandbox")
            .body(flag)
    }

    @GetMapping("/api/admin/translations")
    fun overview(@AuthenticationPrincipal jwt: Jwt): TranslationOverview = admin(jwt) { translations.overview() }

    @PostMapping("/api/admin/translations/reload")
    fun reload(@AuthenticationPrincipal jwt: Jwt): TranslationOverview = admin(jwt) {
        translations.reload()
        translations.overview()
    }

    @GetMapping("/api/admin/translations/file")
    fun download(@AuthenticationPrincipal jwt: Jwt, @RequestParam path: String): ResponseEntity<ByteArray> = admin(jwt) {
        val content = translations.read(path)
        ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(path.substringAfterLast('/')).build().toString())
            .body(content)
    }

    @PutMapping("/api/admin/translations/file")
    fun upload(@AuthenticationPrincipal jwt: Jwt, @RequestParam path: String, @RequestParam file: MultipartFile): TranslationOverview = admin(jwt) {
        translations.write(path, file.bytes)
        translations.overview()
    }

    /** Writes the files of a ZIP, e.g. a changed export, to the folder at once. */
    @PostMapping("/api/admin/translations/import")
    fun import(@AuthenticationPrincipal jwt: Jwt, @RequestParam file: MultipartFile): TranslationImport = admin(jwt) {
        TranslationImport(translations.import(file.bytes), translations.overview())
    }

    @DeleteMapping("/api/admin/translations/file")
    fun delete(@AuthenticationPrincipal jwt: Jwt, @RequestParam path: String): TranslationOverview = admin(jwt) {
        translations.delete(path)
        translations.overview()
    }

    @PostMapping("/api/admin/translations/languages")
    fun create(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: CreateLanguageRequest): TranslationLanguage = admin(jwt) {
        translations.create(request.code)
    }

    @DeleteMapping("/api/admin/translations/languages/{language}")
    fun deleteLanguage(@AuthenticationPrincipal jwt: Jwt, @PathVariable language: String): TranslationOverview = admin(jwt) {
        translations.deleteLanguage(language)
        translations.overview()
    }

    @GetMapping("/api/admin/translations/languages/{language}/{file}")
    fun entries(@AuthenticationPrincipal jwt: Jwt, @PathVariable language: String, @PathVariable file: String): TranslationEntries =
        admin(jwt) { translations.entries(language, file) }

    @PutMapping("/api/admin/translations/languages/{language}/{file}")
    fun save(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable language: String,
        @PathVariable file: String,
        @RequestBody request: SaveTranslationEntries,
    ): TranslationEntries = admin(jwt) { translations.save(language, file, request.entries) }

    /** The files of a language, or of all without one, the database's names among them, as a ZIP. */
    @GetMapping("/api/admin/translations/export")
    fun export(@AuthenticationPrincipal jwt: Jwt, @RequestParam(required = false) language: String?): ResponseEntity<ByteArray> = admin(jwt) {
        val name = "moneylog-translations${language?.let { "-$it" }.orEmpty()}.zip"
        ResponseEntity.ok()
            .contentType(MediaType.valueOf("application/zip"))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
            .body(translations.export(language))
    }

    @ExceptionHandler(IllegalArgumentException::class)
    fun invalid(exception: IllegalArgumentException) =
        ResponseEntity.status(HttpStatus.BAD_REQUEST).body(mapOf("error" to (exception.message ?: "Invalid request.")))

    @ExceptionHandler(NoSuchElementException::class)
    fun missing(exception: NoSuchElementException) =
        ResponseEntity.status(HttpStatus.NOT_FOUND).body(mapOf("error" to (exception.message ?: "Not found.")))

    private fun <T> admin(jwt: Jwt, action: () -> T): T {
        users.requireAdmin(jwt.userId())
        return action()
    }
}
