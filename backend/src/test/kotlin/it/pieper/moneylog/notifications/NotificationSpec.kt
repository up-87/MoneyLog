package it.pieper.moneylog.notifications

import io.kotest.core.extensions.Extension
import io.kotest.core.spec.style.FunSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.shouldBe
import it.pieper.moneylog.auth.application.UserStore
import it.pieper.moneylog.jooq.tables.references.NOTIFICATIONS
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.LocalDate
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationSpec : FunSpec() {
    override fun extensions(): List<Extension> = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var userStore: UserStore
    @Autowired private lateinit var notifications: NotificationService
    @Autowired private lateinit var dsl: DSLContext

    private fun account() = UUID.randomUUID().toString().take(8).let { userStore.create("n$it", "n$it@example.test", "correct horse battery staple").id }
    private fun MockHttpServletRequestBuilder.by(userId: UUID) = with(jwt().jwt { it.subject(userId.toString()) }).with(csrf())

    init {
        test("an account reads its own notifications, newest first, marks them read and throws them away") {
            val user = account()
            val other = account()
            notifications.termsWithdrawn(listOf(user, other), LocalDate.of(2027, 1, 1))
            notifications.termsWithdrawn(listOf(user), LocalDate.of(2027, 2, 1))

            mockMvc.perform(get("/api/notifications").by(user)).andExpect(status().isOk)
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].type").value("TERMS_WITHDRAWN"))
                .andExpect(jsonPath("$[0].subject").value("2027-02-01"))
                .andExpect(jsonPath("$[1].subject").value("2027-01-01"))
                .andExpect(jsonPath("$[0].read").value(false))

            mockMvc.perform(post("/api/notifications/read").by(user)).andExpect(status().isNoContent)
            mockMvc.perform(get("/api/notifications").by(user)).andExpect(jsonPath("$[0].read").value(true)).andExpect(jsonPath("$[1].read").value(true))
            // Another's stay as they are.
            mockMvc.perform(get("/api/notifications").by(other)).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].read").value(false))

            mockMvc.perform(delete("/api/notifications").by(user)).andExpect(status().isNoContent)
            mockMvc.perform(get("/api/notifications").by(user)).andExpect(jsonPath("$.length()").value(0))
            mockMvc.perform(get("/api/notifications").by(other)).andExpect(jsonPath("$.length()").value(1))
        }

        test("an account's notifications go with it") {
            val user = account()
            notifications.termsWithdrawn(listOf(user), LocalDate.of(2027, 1, 1))
            userStore.deleteAccount(user, "correct horse battery staple")

            dsl.fetchCount(NOTIFICATIONS, NOTIFICATIONS.USER_ID.eq(user)) shouldBe 0
        }
    }
}
