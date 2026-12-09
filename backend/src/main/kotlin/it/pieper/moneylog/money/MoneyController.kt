package it.pieper.moneylog.money

import it.pieper.moneylog.auth.security.userId
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.util.UUID

/** What an account logs of its money; only ever its own, and nothing for the administrator. */
@RestController
@RequestMapping("/api/money")
class MoneyController(
    private val categories: CategoryService,
    private val payees: PayeeService,
    private val entries: EntryService,
    private val overview: OverviewService,
    private val insights: InsightsService,
) {
    @GetMapping("/settings")
    fun settings(@AuthenticationPrincipal jwt: Jwt) = categories.settings(jwt.userId())

    @PutMapping("/settings")
    fun saveSettings(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: MoneySettings) = categories.saveSettings(jwt.userId(), request)

    // --- Categories -------------------------------------------------------------------------------

    @GetMapping("/categories")
    fun categories(@AuthenticationPrincipal jwt: Jwt) = categories.categories(jwt.userId())

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    fun createCategory(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: CategoryRequest) = categories.create(jwt.userId(), request)

    @PutMapping("/categories/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun reorderCategories(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: CategoryOrderRequest) = categories.reorder(jwt.userId(), request)

    @PutMapping("/categories/{id}")
    fun updateCategory(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: CategoryRequest) =
        categories.update(jwt.userId(), id, request)

    @DeleteMapping("/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteCategory(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = categories.delete(jwt.userId(), id)

    // --- Payees -----------------------------------------------------------------------------------

    @GetMapping("/payees")
    fun payees(@AuthenticationPrincipal jwt: Jwt) = payees.payees(jwt.userId())

    @PostMapping("/payees")
    @ResponseStatus(HttpStatus.CREATED)
    fun createPayee(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: PayeeRequest) = payees.create(jwt.userId(), request)

    @PutMapping("/payees/{id}")
    fun updatePayee(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: PayeeRequest) =
        payees.update(jwt.userId(), id, request)

    @DeleteMapping("/payees/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deletePayee(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = payees.delete(jwt.userId(), id)

    // --- Entries ----------------------------------------------------------------------------------

    @PostMapping("/entries")
    @ResponseStatus(HttpStatus.CREATED)
    fun createEntry(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: EntryRequest) = entries.create(jwt.userId(), request)

    /** Every entry, newest first, for downloading them all. */
    @GetMapping("/entries")
    fun allEntries(@AuthenticationPrincipal jwt: Jwt) = entries.all(jwt.userId())

    /** Rows of a bank statement, as entries; rows imported before are left out. */
    @PostMapping("/entries/import")
    fun importEntries(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: ImportRequest) = entries.importRows(jwt.userId(), request)

    /** Which of the rows of a bank statement were imported before, by their fingerprints. */
    @PostMapping("/entries/import/known")
    fun knownImports(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: KnownRequest) = mapOf("refs" to entries.known(jwt.userId(), request.refs))

    @GetMapping("/entries/{id}")
    fun entry(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = entries.entry(jwt.userId(), id)

    @PutMapping("/entries/{id}")
    fun updateEntry(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody request: EntryRequest) =
        entries.update(jwt.userId(), id, request)

    @DeleteMapping("/entries/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteEntry(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = entries.delete(jwt.userId(), id)

    @GetMapping("/recurrences")
    fun recurrences(@AuthenticationPrincipal jwt: Jwt) = entries.recurrences(jwt.userId())

    @DeleteMapping("/recurrences/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun stopRecurrence(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = entries.stopRecurrence(jwt.userId(), id)

    // --- Timeline and overview --------------------------------------------------------------------

    @GetMapping("/timeline")
    fun timeline(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
        @RequestParam(required = false) kind: MoneyKind?,
        @RequestParam(required = false) category: String?,
        @RequestParam(required = false) payee: UUID?,
        @RequestParam(required = false) q: String?,
    ) = entries.timeline(
        jwt.userId(), from, to,
        TimelineFilter(
            kind = kind,
            // "none" asks for the entries without a category.
            categoryId = category?.takeIf { it != "none" }?.let(UUID::fromString),
            uncategorized = category == "none",
            payeeId = payee,
            text = q,
        ),
    )

    @GetMapping("/timeline/days")
    fun days(@AuthenticationPrincipal jwt: Jwt) = mapOf("days" to entries.days(jwt.userId()))

    @GetMapping("/overview")
    fun overview(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
    ) = overview.overview(jwt.userId(), from, to)

    @GetMapping("/insights")
    fun insights(@AuthenticationPrincipal jwt: Jwt) = insights.insights(jwt.userId())
}
