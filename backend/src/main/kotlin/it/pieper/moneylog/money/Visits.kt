package it.pieper.moneylog.money

import it.pieper.moneylog.auth.security.userId
import it.pieper.moneylog.jooq.tables.references.CATEGORIES
import it.pieper.moneylog.jooq.tables.references.ENTRIES
import it.pieper.loglib.federation.Members
import it.pieper.moneylog.peer.PeerPortGuard
import it.pieper.moneylog.translations.TranslationService
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.slf4j.LoggerFactory
import org.springframework.core.ParameterizedTypeReference
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClientException
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.ObjectMapper
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/** A visit in PlaceLog as MoneyLog learns of it, to link an entry to it; nothing of it is kept here. */
data class PlaceVisit(
    val id: UUID,
    /** Its page in PlaceLog, e.g. /parks/visits/k7f3q2xm-phantasialand-2026-08-14. */
    val path: String,
    val placeName: String,
    /** The place's town, as written there, e.g. "Brühl, North Rhine-Westphalia". */
    val city: String? = null,
    val country: String? = null,
    /** PLANNED, ACTIVE, DONE or CANCELLED. */
    val status: String,
    val startsOn: LocalDate,
    val endsOn: LocalDate? = null,
)

/**
 * The account's visits in PlaceLog, with PlaceLog's [url] for links to them; [available] false while
 * there is no PlaceLog to ask, or it cannot be reached.
 */
data class PlaceVisits(val available: Boolean, val url: String? = null, val visits: List<PlaceVisit> = emptyList())

/** What was spent on a visit, per category, as PlaceLog shows it on the visit's page. */
data class VisitSpending(val currency: String, val total: BigDecimal, val categories: List<VisitCategorySpending>)

data class VisitCategorySpending(val name: String, val color: String, val amount: BigDecimal, val entries: Int)

/**
 * The link between MoneyLog's entries and PlaceLog's visits: an entry keeps a visit's id, nothing
 * more. MoneyLog asks PlaceLog for the account's visits of a day, and PlaceLog asks MoneyLog what
 * was spent on a visit; both over the federation, with the same account id in both.
 */
@Service
class VisitLinks(
    private val members: Members,
    private val properties: it.pieper.moneylog.peer.FederationProperties,
    private val dsl: DSLContext,
    private val categories: CategoryService,
    private val translations: TranslationService,
    private val json: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** The account's visits on [day]: those that span it, and one still going on. */
    fun visits(userId: UUID, day: LocalDate): PlaceVisits {
        val placeLog = members.get(PLACE_LOG) ?: return PlaceVisits(false)
        return try {
            val found = placeLog.get("/peer/places/visits?account=$userId&day=$day", object : ParameterizedTypeReference<List<PlaceVisit>>() {})
            PlaceVisits(true, publicUrl(), found.orEmpty())
        } catch (unreachable: RestClientException) {
            log.info("PlaceLog cannot be reached for visits: {}", unreachable.message)
            PlaceVisits(false)
        }
    }

    /** One of the account's visits, e.g. the one an entry is linked to; null when it is gone or PlaceLog cannot say. */
    fun visit(userId: UUID, id: UUID): PlaceVisit? {
        val placeLog = members.get(PLACE_LOG) ?: return null
        return try {
            placeLog.get("/peer/places/visits/$id?account=$userId", object : ParameterizedTypeReference<PlaceVisit>() {})
        } catch (_: HttpClientErrorException.NotFound) {
            null
        } catch (unreachable: RestClientException) {
            log.info("PlaceLog cannot be reached for a visit: {}", unreachable.message)
            null
        }
    }

    /** What the account spent on the visit, per category, largest first; categories named in [language]. */
    @Transactional
    fun spending(userId: UUID, visitId: UUID, language: String): VisitSpending {
        val currency = categories.settings(userId).currency
        val presets = presetNames(language)
        val rows = dsl.select(CATEGORIES.PRESET, CATEGORIES.NAME, CATEGORIES.COLOR, DSL.sum(ENTRIES.AMOUNT), DSL.count())
            .from(ENTRIES)
            .leftJoin(CATEGORIES).on(CATEGORIES.ID.eq(ENTRIES.CATEGORY_ID))
            .where(ENTRIES.USER_ID.eq(userId), ENTRIES.VISIT_ID.eq(visitId), ENTRIES.KIND.eq(MoneyKind.EXPENSE))
            .groupBy(ENTRIES.CATEGORY_ID, CATEGORIES.PRESET, CATEGORIES.NAME, CATEGORIES.COLOR)
            .orderBy(DSL.sum(ENTRIES.AMOUNT).desc())
            .fetch {
                val name = it.value2() ?: it.value1()?.let { preset -> presets[preset] ?: preset } ?: presets[UNCATEGORIZED] ?: "Uncategorized"
                VisitCategorySpending(name, it.value3() ?: "gray", it.value4()!!, it.value5()!!)
            }
        return VisitSpending(currency, rows.sumOf(VisitCategorySpending::amount).setScale(2), rows)
    }

    /** PlaceLog's address as its users open it, for links to a visit's page there. */
    private fun publicUrl(): String? = properties.member(PLACE_LOG)?.publicUrl?.trimEnd('/')?.takeIf(String::isNotEmpty)

    /** The preset categories' names in [language], else in English, from the pages' own texts. */
    private fun presetNames(language: String): Map<String, String> {
        val texts = (translations.pageTexts(language, "money") ?: translations.pageTexts("en", "money")) ?: return emptyMap()
        val money = json.readTree(texts)
        val presets = money.path("preset")
        return presets.propertyNames().associateWith { presets.path(it).asString() } + (UNCATEGORIZED to money.path("uncategorized").asString())
    }

    companion object {
        const val PLACE_LOG = "PlaceLog"
        private const val UNCATEGORIZED = "__uncategorized"
    }
}

@RestController
class VisitController(private val links: VisitLinks) {
    /** The account's visits in PlaceLog on [day], to link an entry to one. */
    @GetMapping("/api/money/visits")
    fun visits(@AuthenticationPrincipal jwt: Jwt, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) day: LocalDate) =
        links.visits(jwt.userId(), day)

    @GetMapping("/api/money/visits/{id}")
    fun visit(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) =
        links.visit(jwt.userId(), id) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Visit was not found.")
}

/** What PlaceLog asks of MoneyLog about money, on the internal port only and signed by PlaceLog. */
@RestController
@RequestMapping("/peer/money")
class MoneyForMembers(private val links: VisitLinks) {
    @GetMapping("/visits/{id}")
    fun spending(
        @RequestAttribute(PeerPortGuard.SENDER) sender: String,
        @PathVariable id: UUID,
        @RequestParam account: UUID,
        @RequestParam(defaultValue = "en") language: String,
    ): VisitSpending {
        if (sender != VisitLinks.PLACE_LOG) throw ResponseStatusException(HttpStatus.FORBIDDEN)
        return links.spending(account, id, language)
    }
}
