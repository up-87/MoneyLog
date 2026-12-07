package it.pieper.moneylog.money

import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.peer.FakeMembers
import it.pieper.moneylog.peer.PeerTest
import it.pieper.moneylog.peer.fromPeer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate
import java.util.UUID

@PeerTest
class VisitLinkSpec : FunSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var members: FakeMembers

    private val json = JsonMapper.builder().build()

    private fun account() = UUID.randomUUID().toString().take(8).let { userStore.create("v$it", "v$it@example.test", "correct horse battery staple").id }
    private fun MockHttpServletRequestBuilder.by(userId: UUID) = with(jwt().jwt { it.subject(userId.toString()) }).with(csrf())

    private fun log(user: UUID, body: Map<String, Any?>) = json.readTree(
        mockMvc.perform(post("/api/money/entries").by(user).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
            .andExpect(status().isCreated).andReturn().response.contentAsString,
    )

    private fun categoryId(user: UUID, preset: String) =
        json.readTree(mockMvc.perform(get("/api/money/categories").by(user)).andReturn().response.contentAsString)
            .first { it["preset"]?.stringValue() == preset }["id"].stringValue()

    init {
        beforeTest { members.reset() }

        test("the visits of a day come from PlaceLog, asked for the same account") {
            val user = account()
            val visit = PlaceVisit(UUID.randomUUID(), "/parks/visits/k7f3q2xm-phantasialand-2026-08-14", "Phantasialand", "Brühl", "DE", "ACTIVE", LocalDate.of(2026, 8, 14))
            members.placeLog.answers = { path -> if (path.startsWith("/peer/places/visits?")) listOf(visit) else null }
            val answer = mockMvc.perform(get("/api/money/visits?day=2026-08-14").by(user)).andExpect(status().isOk).andReturn().response.contentAsString
            answer shouldContain "\"available\":true"
            answer shouldContain "\"url\":\"https://placelog.example.test\""
            answer shouldContain "\"placeName\":\"Phantasialand\""
            members.placeLog.asked shouldContain "/peer/places/visits?account=$user&day=2026-08-14"

            members.placeLog.reachable = false
            mockMvc.perform(get("/api/money/visits?day=2026-08-14").by(user)).andReturn().response.contentAsString shouldContain "\"available\":false"
        }

        test("an entry keeps the visit's id, and only that") {
            val user = account()
            val visit = UUID.randomUUID()
            val entry = log(user, mapOf("day" to "2026-08-14", "amount" to 45, "visitId" to visit))
            entry["visitId"].stringValue() shouldBe visit.toString()
        }

        test("PlaceLog learns what was spent on a visit, per category, named in the reader's language") {
            val user = account()
            val visit = UUID.randomUUID()
            log(user, mapOf("day" to "2026-08-14", "amount" to 45, "visitId" to visit, "categoryId" to categoryId(user, "LEISURE")))
            log(user, mapOf("day" to "2026-08-14", "amount" to 12.5, "visitId" to visit, "categoryId" to categoryId(user, "DINING")))
            log(user, mapOf("day" to "2026-08-14", "amount" to 7.5, "visitId" to visit, "categoryId" to categoryId(user, "DINING")))
            log(user, mapOf("day" to "2026-08-14", "amount" to 99, "categoryId" to categoryId(user, "DINING")))
            log(user, mapOf("day" to "2026-08-14", "amount" to 3, "visitId" to visit))

            val path = "/peer/money/visits/$visit?account=$user&language=de"
            val answer = json.readTree(mockMvc.perform(get(path).fromPeer("GET", path, from = "PlaceLog")).andExpect(status().isOk).andReturn().response.contentAsString)
            answer["currency"].stringValue() shouldBe "EUR"
            answer["total"].decimalValue().compareTo(java.math.BigDecimal(68)) shouldBe 0
            answer["categories"].toList().map { it["name"].stringValue() to it["amount"].decimalValue().toInt() } shouldBe
                listOf("Freizeit" to 45, "Essen gehen" to 20, "Ohne Kategorie" to 3)
            answer["categories"][1]["color"].stringValue() shouldBe "orange"

            // Only PlaceLog asks this.
            mockMvc.perform(get(path).fromPeer("GET", path, from = "MediaLog")).andExpect(status().isForbidden)
        }
    }
}
