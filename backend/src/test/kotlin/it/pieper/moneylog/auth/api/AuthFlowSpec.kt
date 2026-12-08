package it.pieper.moneylog.auth.api

import it.pieper.moneylog.Gender
import it.pieper.moneylog.auth.persistence.RefreshTokenRepository
import it.pieper.moneylog.auth.persistence.UserRepository
import it.pieper.moneylog.auth.application.EmailVerificationService
import it.pieper.moneylog.auth.security.AccountThrottle
import it.pieper.moneylog.jooq.tables.references.REFRESH_TOKENS
import it.pieper.moneylog.jooq.tables.references.USERS
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.spring.SpringExtension
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import jakarta.servlet.http.Cookie
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.request.RequestPostProcessor
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import tools.jackson.databind.ObjectMapper
import it.pieper.loglib.federation.SingleSignOn
import org.jooq.DSLContext
import it.pieper.moneylog.jooq.tables.references.EMAIL_VERIFICATIONS
import it.pieper.moneylog.jooq.tables.references.INSTALLATION_SETTINGS
import it.pieper.moneylog.settings.InstallationSettings
import it.pieper.moneylog.settings.MailSettings
import java.time.LocalDate
import java.time.OffsetDateTime

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthFlowSpec : BehaviorSpec() {
    override fun extensions() = listOf(SpringExtension)

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var userRepository: UserRepository
    @Autowired private lateinit var refreshTokenRepository: RefreshTokenRepository
    @Autowired private lateinit var emailVerification: EmailVerificationService
    @Autowired private lateinit var throttle: AccountThrottle
    @Autowired private lateinit var dsl: DSLContext
    @Autowired private lateinit var settings: InstallationSettings

    data class AuthSession(val response: AuthResponse, val refreshCookie: Cookie)

    init {
        beforeEach {
            refreshTokenRepository.deleteAll()
            userRepository.deleteAll()
            throttle.reset()
        }

        given("a new user") {
            `when`("the user registers") {
                then("the account waits for its email address and signs in once the code confirms it") {
                    val registered = postJson(
                        "/auth/register",
                        RegisterRequest("uwe", "uwe@example.com", "tricycle-harbor-42", LocalDate.of(1980, 5, 3), Gender.MALE, acceptedTerms = true),
                        HttpStatus.CREATED,
                    )
                    registered.response.getCookie(AuthCookieService.REFRESH_COOKIE) shouldBe null
                    // Mail is switched off in tests, so the code comes back for the page to show.
                    val code = verification(registered).verificationCode.shouldNotBeNull()

                    val blocked = postJson("/auth/login", LoginRequest("uwe", "tricycle-harbor-42"), HttpStatus.FORBIDDEN)
                    verification(blocked).emailVerificationRequired.shouldBeTrue()
                    // Signing in hands out a new code; the first one stops working.
                    val newCode = verification(blocked).verificationCode.shouldNotBeNull()
                    postJson("/auth/verify-email", VerifyEmailRequest("uwe", code), HttpStatus.BAD_REQUEST)

                    // Case, spaces and the dash do not matter, and the email address names the account too.
                    val typed = newCode.replace("-", " ").lowercase()
                    val result = postJson("/auth/verify-email", VerifyEmailRequest("Uwe@Example.com", typed), HttpStatus.OK)
                    val body = authResponse(result)
                    val cookie = refreshCookie(result)

                    body.accessToken.isNotBlank().shouldBeTrue()
                    body.tokenType shouldBe "Bearer"
                    body.expiresIn shouldBe 900
                    cookie.isHttpOnly.shouldBeTrue()
                    cookie.secure.shouldBeFalse()
                    result.response.getHeader(HttpHeaders.SET_COOKIE)!!.contains("SameSite=Strict").shouldBeTrue()
                    userRepository.findByUsernameIgnoreCase("uwe")!!.birthDate shouldBe LocalDate.of(1980, 5, 3)
                    userRepository.findByUsernameIgnoreCase("uwe")!!.gender shouldBe Gender.MALE
                    // A confirmed code is used up.
                    postJson("/auth/verify-email", VerifyEmailRequest("uwe", newCode), HttpStatus.BAD_REQUEST)
                    fun lastLogin() = dsl.select(USERS.LAST_LOGIN_AT).from(USERS).where(USERS.USERNAME.eq("uwe")).fetchSingle(USERS.LAST_LOGIN_AT)
                    // Only signing in with the password counts, not the confirmation's.
                    lastLogin() shouldBe null
                    postJson("/auth/login", LoginRequest("uwe", "tricycle-harbor-42"), HttpStatus.OK)
                    lastLogin().shouldNotBeNull()
                }

                then("a few wrong codes use the code up") {
                    val code = verification(
                        postJson("/auth/register", RegisterRequest("guessed", "guessed@example.com", "tricycle-harbor-42", acceptedTerms = true), HttpStatus.CREATED),
                    ).verificationCode.shouldNotBeNull()
                    repeat(5) { postJson("/auth/verify-email", VerifyEmailRequest("guessed", "AAAA-AAAA"), HttpStatus.BAD_REQUEST) }

                    postJson("/auth/verify-email", VerifyEmailRequest("guessed", code), HttpStatus.BAD_REQUEST)
                }

                then("a birth date in the future is rejected") {
                    postJson(
                        "/auth/register",
                        RegisterRequest("future", "future@example.com", "tricycle-harbor-42", LocalDate.now().plusDays(1), acceptedTerms = true),
                        HttpStatus.BAD_REQUEST,
                    )
                    userRepository.count() shouldBe 0
                }
            }
        }

        given("an existing user") {
            beforeEach { register("loginuser") }

            `when`("the user logs in with the correct password") {
                then("the API returns a new cookie-backed session") {
                    val result = postJson(
                        "/auth/login",
                        LoginRequest("loginuser", "tricycle-harbor-42"),
                        HttpStatus.OK,
                    )
                    authResponse(result).accessToken.isNotBlank().shouldBeTrue()
                    refreshCookie(result).isHttpOnly.shouldBeTrue()
                    // Without a federation there is no other app to sign in to.
                    result.response.getCookie(SingleSignOn.SESSION_COOKIE) shouldBe null
                }
            }

            `when`("the user logs in with the email address instead of the username") {
                then("the API accepts it regardless of case") {
                    val result = postJson(
                        "/auth/login",
                        LoginRequest(" LoginUser@Example.com ", "tricycle-harbor-42"),
                        HttpStatus.OK,
                    )
                    authResponse(result).accessToken.isNotBlank().shouldBeTrue()
                }
            }

            `when`("the user logs in with a wrong password") {
                then("the API rejects the login with a generic response") {
                    val result = postJson(
                        "/auth/login",
                        LoginRequest("loginuser", "wrong-password"),
                        HttpStatus.UNAUTHORIZED,
                    )
                    result.response.contentAsString.contains("Invalid username, email or password").shouldBeTrue()
                }

                then("many of them lock the account for a while, for the right password too, wherever they come from") {
                    repeat(20) { postJson("/auth/login", LoginRequest("LoginUser", "wrong-password"), HttpStatus.UNAUTHORIZED) }

                    postJson("/auth/login", LoginRequest("loginuser", "wrong-password"), HttpStatus.TOO_MANY_REQUESTS)
                    postJson("/auth/login", LoginRequest("loginuser", "tricycle-harbor-42"), HttpStatus.TOO_MANY_REQUESTS)
                    // Counted per name as it was typed: the address still signs in.
                    postJson("/auth/login", LoginRequest("loginuser@example.com", "tricycle-harbor-42"), HttpStatus.OK)
                }

                then("a few of them are forgotten once the right one signed in") {
                    repeat(19) { postJson("/auth/login", LoginRequest("loginuser", "wrong-password"), HttpStatus.UNAUTHORIZED) }
                    postJson("/auth/login", LoginRequest("loginuser", "tricycle-harbor-42"), HttpStatus.OK)
                    postJson("/auth/login", LoginRequest("loginuser", "wrong-password"), HttpStatus.UNAUTHORIZED)
                    postJson("/auth/login", LoginRequest("loginuser", "tricycle-harbor-42"), HttpStatus.OK)
                }
            }
        }

        given("an account someone typed too many wrong passwords for") {
            then("its sign-in is blocked, except in a browser it signed in with before") {
                val registered = postJson(
                    "/auth/register",
                    RegisterRequest("locked", "locked@example.com", "tricycle-harbor-42", acceptedTerms = true),
                    HttpStatus.CREATED,
                )
                val code = verification(registered).verificationCode.shouldNotBeNull()
                val signedIn = postJson("/auth/verify-email", VerifyEmailRequest("locked", code), HttpStatus.OK)
                val device = signedIn.response.getCookie(TrustedDevices.COOKIE).shouldNotBeNull()
                device.isHttpOnly.shouldBeTrue()
                device.path shouldBe "/auth/login"
                register("other")

                listOf("locked", "other").forEach { name ->
                    repeat(20) { postJson("/auth/login", LoginRequest(name, "wrong-password-1"), HttpStatus.UNAUTHORIZED) }
                    postJson("/auth/login", LoginRequest(name, "tricycle-harbor-42"), HttpStatus.TOO_MANY_REQUESTS)
                }

                postJsonWith("/auth/login", LoginRequest("Locked@Example.com", "tricycle-harbor-42"), device, HttpStatus.OK)
                    .response.getCookie(TrustedDevices.COOKIE).shouldNotBeNull()
                // The browser is the one account's, and its cookie cannot be changed to another's.
                postJsonWith("/auth/login", LoginRequest("other", "tricycle-harbor-42"), device, HttpStatus.TOO_MANY_REQUESTS)
                val otherId = userRepository.findByUsernameIgnoreCase("other")!!.id
                val forged = Cookie(TrustedDevices.COOKIE, "$otherId." + device.value.substringAfter('.'))
                postJsonWith("/auth/login", LoginRequest("other", "tricycle-harbor-42"), forged, HttpStatus.TOO_MANY_REQUESTS)
                // Ending the account's other sessions ends what its browsers are trusted with.
                userRepository.incrementSessionVersion(userRepository.findByUsernameIgnoreCase("locked")!!.id)
                postJsonWith("/auth/login", LoginRequest("locked", "tricycle-harbor-42"), device, HttpStatus.TOO_MANY_REQUESTS)
            }
        }

        given("a valid access token") {
            `when`("the user calls the protected hello endpoint") {
                then("the API returns the hello payload and security headers") {
                    val session = register("hellouser")
                    val result = mockMvc.perform(
                        get("/api/hello").header("Authorization", "Bearer ${session.response.accessToken}")
                    ).andExpect(status().isOk).andReturn()
                    val body = objectMapper.readValue(result.response.contentAsString, HelloResponse::class.java)

                    body.message shouldBe "Hello world"
                    body.username shouldBe "hellouser"
                    result.response.getHeader("Content-Security-Policy").shouldNotBeNull()
                }
            }
        }

        given("a valid refresh cookie") {
            `when`("the session is refreshed") {
                then("the API requires CSRF and rotates the refresh token") {
                    val original = register("refreshuser")

                    mockMvc.perform(post("/auth/refresh").cookie(original.refreshCookie))
                        .andExpect(status().isForbidden)

                    val refreshedResult = postWithCookie(
                        "/auth/refresh", original.refreshCookie, HttpStatus.OK, csrf()
                    )
                    authResponse(refreshedResult).accessToken.isNotBlank().shouldBeTrue()
                    val rotatedCookie = refreshCookie(refreshedResult)
                    rotatedCookie.value shouldNotBe original.refreshCookie.value

                    val rejected = postWithCookie(
                        "/auth/refresh", original.refreshCookie, HttpStatus.UNAUTHORIZED, csrf()
                    )
                    // Another tab may already hold the rotated cookie; a rejected refresh must not clear it.
                    rejected.response.getHeader(HttpHeaders.SET_COOKIE) shouldBe null
                    // That was the slower of two tabs: the session goes on.
                    postWithCookie("/auth/refresh", rotatedCookie, HttpStatus.OK, csrf())
                }

                then("a used token that comes back later was copied, which ends the session for both holders") {
                    val original = register("stolenuser")
                    val other = refreshCookie(postJson("/auth/login", LoginRequest("stolenuser", "tricycle-harbor-42"), HttpStatus.OK))
                    val rotated = refreshCookie(postWithCookie("/auth/refresh", original.refreshCookie, HttpStatus.OK, csrf()))
                    dsl.update(REFRESH_TOKENS)
                        .set(REFRESH_TOKENS.USED_AT, OffsetDateTime.now().minusMinutes(5))
                        .where(REFRESH_TOKENS.USED_AT.isNotNull)
                        .execute()

                    postWithCookie("/auth/refresh", original.refreshCookie, HttpStatus.UNAUTHORIZED, csrf())
                    postWithCookie("/auth/refresh", rotated, HttpStatus.UNAUTHORIZED, csrf())
                    // The account's session on another device is none of it.
                    postWithCookie("/auth/refresh", other, HttpStatus.OK, csrf())
                }
            }

            `when`("the user logs out") {
                then("the server revokes the refresh token and clears the cookie") {
                    val session = register("logoutuser")
                    val logout = postWithCookie("/auth/logout", session.refreshCookie, HttpStatus.NO_CONTENT)
                    logout.response.getHeader(HttpHeaders.SET_COOKIE)!!.contains("Max-Age=0").shouldBeTrue()

                    postWithCookie("/auth/refresh", session.refreshCookie, HttpStatus.UNAUTHORIZED, csrf())
                }
            }
        }

        given("a duplicate username") {
            `when`("another registration uses the same username with different casing") {
                then("the API rejects it") {
                    register("caseuser")
                    postJson(
                        "/auth/register",
                        RegisterRequest("CASEUSER", "caseuser2@example.com", "tricycle-harbor-42", acceptedTerms = true),
                        HttpStatus.BAD_REQUEST,
                    )
                }
            }
        }

        given("an email address that has an account already") {
            then("registering with it answers as for a new account, without making one or handing out a code") {
                register("holder")
                val answer = verification(
                    postJson(
                        "/auth/register",
                        RegisterRequest("second", "Holder@Example.com", "tricycle-harbor-42", acceptedTerms = true),
                        HttpStatus.CREATED,
                    ),
                )

                answer.username shouldBe "second"
                answer.email shouldBe "holder@example.com"
                answer.verificationCode shouldBe null
                userRepository.existsByUsernameIgnoreCase("second").shouldBeFalse()
                userRepository.count() shouldBe 1
            }
        }

        given("a MoneyLog that cannot send emails, outside development") {
            then("nobody registers, and no code is handed out on screen") {
                register("stranded")
                emailVerification.codesOnScreen = false
                try {
                    val refused = postJson(
                        "/auth/register",
                        RegisterRequest("nomail", "nomail@example.com", "tricycle-harbor-42", acceptedTerms = true),
                        HttpStatus.BAD_REQUEST,
                    )
                    refused.response.contentAsString.contains("cannot send emails").shouldBeTrue()
                    userRepository.existsByUsernameIgnoreCase("nomail").shouldBeFalse()
                    val reset = postJson("/auth/password-reset", PasswordResetRequest("stranded"), HttpStatus.ACCEPTED)
                    objectMapper.readValue(reset.response.contentAsString, PasswordResetResponse::class.java).verificationCode shouldBe null
                } finally {
                    emailVerification.codesOnScreen = true
                }
            }
        }

        given("an account whose confirmation email went out a moment ago") {
            then("signing in sends no second code, and the first still confirms the address") {
                val registered = postJson(
                    "/auth/register",
                    RegisterRequest("waiting", "waiting@example.com", "tricycle-harbor-42", acceptedTerms = true),
                    HttpStatus.CREATED,
                )
                val code = verification(registered).verificationCode.shouldNotBeNull()
                settings.updateMail(MailSettings(enabled = true, host = "smtp.invalid", from = "moneylog@example.test"))
                try {
                    // Nothing is sent: the server named here could not be reached.
                    val again = postJson("/auth/login", LoginRequest("waiting", "tricycle-harbor-42"), HttpStatus.FORBIDDEN)
                    verification(again).verificationCode shouldBe null
                    postJson("/auth/password-reset", PasswordResetRequest("waiting"), HttpStatus.ACCEPTED)
                    postJson("/auth/password-reset", PasswordResetRequest("waiting"), HttpStatus.ACCEPTED)
                    postJson("/auth/verify-email", VerifyEmailRequest("waiting", code), HttpStatus.OK)
                } finally {
                    dsl.deleteFrom(INSTALLATION_SETTINGS).execute()
                    settings.forget()
                }
            }
        }

        given("a mail server that takes no email for the address") {
            then("registering and changing the address say so, and leave nothing behind") {
                val session = register("reachable")
                settings.updateMail(MailSettings(enabled = true, host = "smtp.invalid", from = "moneylog@example.test"))
                try {
                    val refused = postJson(
                        "/auth/register",
                        RegisterRequest("unreached", "unreached@example.com", "tricycle-harbor-42", acceptedTerms = true),
                        HttpStatus.BAD_REQUEST,
                    )
                    refused.response.contentAsString.contains("The confirmation email could not be sent. Check the address.").shouldBeTrue()
                    userRepository.existsByUsernameIgnoreCase("unreached").shouldBeFalse()

                    mockMvc.perform(
                        put("/api/account/email")
                            .with(csrf())
                            .header("Authorization", "Bearer ${session.response.accessToken}")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(ChangeEmailRequest("elsewhere@example.com", "tricycle-harbor-42"))),
                    ).andExpect(status().isBadRequest)
                        .andExpect { it.response.contentAsString.contains("The confirmation email could not be sent. Check the address.").shouldBeTrue() }
                    emailVerification.pendingChange(userRepository.findByUsernameIgnoreCase("reachable")!!.id) shouldBe null
                } finally {
                    dsl.deleteFrom(INSTALLATION_SETTINGS).execute()
                    settings.forget()
                }
            }
        }

        given("an account whose owner asks for another confirmation email") {
            then("a new code replaces the first once a minute has passed, and nothing tells whether an account waits") {
                val registered = postJson(
                    "/auth/register",
                    RegisterRequest("patient", "patient@example.com", "tricycle-harbor-42", acceptedTerms = true),
                    HttpStatus.CREATED,
                )
                val first = verification(registered).verificationCode.shouldNotBeNull()
                fun resend(login: String) = objectMapper.readValue(
                    postJson("/auth/verify-email/resend", ResendVerificationRequest(login), HttpStatus.ACCEPTED).response.contentAsString,
                    ResendVerificationResponse::class.java,
                ).verificationCode

                // Too early: the first email is hardly there yet.
                resend("patient") shouldBe null
                resend("nobody") shouldBe null
                dsl.update(EMAIL_VERIFICATIONS)
                    .set(EMAIL_VERIFICATIONS.CREATED_AT, OffsetDateTime.now().minusMinutes(2))
                    .execute()
                val second = resend("patient@example.com").shouldNotBeNull()
                postJson("/auth/verify-email", VerifyEmailRequest("patient", first), HttpStatus.BAD_REQUEST)
                postJson("/auth/verify-email", VerifyEmailRequest("patient", second), HttpStatus.OK)
                // A confirmed account gets none.
                resend("patient") shouldBe null
            }
        }

        given("a password anyone would guess") {
            then("it is refused for a new account") {
                listOf("password123", "aaaaaaaa", "Guessable", "guessable@example.com").forEach { password ->
                    postJson(
                        "/auth/register",
                        RegisterRequest("guessable", "guessable@example.com", password, acceptedTerms = true),
                        HttpStatus.BAD_REQUEST,
                    )
                }
                userRepository.count() shouldBe 0
            }
        }

        given("unsafe registration input") {
            then("usernames are restricted to ASCII letters and numbers") {
                // A UUID must never be a username: profile links use the user id as their permanent part.
                listOf(
                    "user-name", "user_name", "usér", "用户", "<script>", "123e4567-e89b-12d3-a456-426614174000",
                ).forEachIndexed { index, username ->
                    postJson(
                        "/auth/register",
                        RegisterRequest(username, "invalid$index@example.com", "tricycle-harbor-42", acceptedTerms = true),
                        HttpStatus.BAD_REQUEST,
                    )
                }
                userRepository.count() shouldBe 0
            }

            then("valid mixed-case alphanumeric usernames remain supported") {
                postJson(
                    "/auth/register",
                    RegisterRequest("User123", "user123@example.com", "tricycle-harbor-42", acceptedTerms = true),
                    HttpStatus.CREATED,
                )
                userRepository.existsByUsernameIgnoreCase("user123").shouldBeTrue()
            }

            then("oversized credentials are rejected before password hashing or persistence") {
                postJson(
                    "/auth/register",
                    RegisterRequest("SafeUser", "safe@example.com", "x".repeat(73), acceptedTerms = true),
                    HttpStatus.BAD_REQUEST,
                )
                postJson(
                    "/auth/register",
                    RegisterRequest("SafeUser", "${"a".repeat(250)}@example.com", "tricycle-harbor-42", acceptedTerms = true),
                    HttpStatus.BAD_REQUEST,
                )
                userRepository.count() shouldBe 0
            }
        }

        given("an authenticated user changing their password") {
            then("the current password is verified and only the new password works afterward") {
                val session = register("passworduser")
                mockMvc.perform(
                    post("/api/password")
                        .with(csrf())
                        .header("Authorization", "Bearer ${session.response.accessToken}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            objectMapper.writeValueAsString(
                                ChangePasswordRequest("wrong-password", "changed123"),
                            ),
                        ),
                ).andExpect(status().isUnauthorized)

                mockMvc.perform(
                    post("/api/password")
                        .with(csrf())
                        .header("Authorization", "Bearer ${session.response.accessToken}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            objectMapper.writeValueAsString(
                                ChangePasswordRequest("tricycle-harbor-42", "changed123"),
                            ),
                        ),
                ).andExpect(status().isOk)

                postJson(
                    "/auth/login",
                    LoginRequest("passworduser", "tricycle-harbor-42"),
                    HttpStatus.UNAUTHORIZED,
                )
                postJson(
                    "/auth/login",
                    LoginRequest("passworduser", "changed123"),
                    HttpStatus.OK,
                )
            }

            then("it ends every other session at once and keeps the one that changed it") {
                val current = register("sessionuser")
                val other = authResponse(
                    postJson("/auth/login", LoginRequest("sessionuser", "tricycle-harbor-42"), HttpStatus.OK),
                )
                hello(other.accessToken).andExpect(status().isOk)

                val changed = mockMvc.perform(
                    post("/api/password")
                        .with(csrf())
                        .header("Authorization", "Bearer ${current.response.accessToken}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            objectMapper.writeValueAsString(
                                ChangePasswordRequest("tricycle-harbor-42", "changed123"),
                            ),
                        ),
                ).andExpect(status().isOk).andReturn()

                hello(other.accessToken).andExpect(status().isUnauthorized)
                hello(current.response.accessToken).andExpect(status().isUnauthorized)
                hello(authResponse(changed).accessToken).andExpect(status().isOk)
            }
        }

        given("a user changing their username") {
            then("the password is required, taken names are rejected and the session survives the rename") {
                val session = register("renameuser")
                register("takenname")
                fun rename(username: String, password: String) = mockMvc.perform(
                    put("/api/account/username")
                        .with(csrf())
                        .header("Authorization", "Bearer ${session.response.accessToken}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ChangeUsernameRequest(username, password))),
                )

                rename("NewName1", "wrong-password").andExpect(status().isUnauthorized)
                rename("TakenName", "tricycle-harbor-42").andExpect(status().isBadRequest)
                rename("bad-name", "tricycle-harbor-42").andExpect(status().isBadRequest)
                rename("NewName1", "tricycle-harbor-42").andExpect(status().isOk)
                    .andExpect { it.response.contentAsString shouldBe """{"username":"NewName1"}""" }
                // A change of case only is a valid rename of one's own name.
                rename("newname1", "tricycle-harbor-42").andExpect(status().isOk)

                // The access token identifies the user by id, so it keeps working and reports the new name.
                hello(session.response.accessToken).andExpect(status().isOk)
                    .andExpect { it.response.contentAsString.contains("\"username\":\"newname1\"") shouldBe true }
                postJson("/auth/login", LoginRequest("renameuser", "tricycle-harbor-42"), HttpStatus.UNAUTHORIZED)
                postJson("/auth/login", LoginRequest("newname1", "tricycle-harbor-42"), HttpStatus.OK)
            }
        }

        given("a user changing their email address") {
            then("the password is required and the old address stays until the code sent to the new one confirms it") {
                val session = register("mailuser")
                register("othermail")
                fun request(email: String, password: String) = mockMvc.perform(
                    put("/api/account/email")
                        .with(csrf())
                        .header("Authorization", "Bearer ${session.response.accessToken}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ChangeEmailRequest(email, password))),
                )
                fun confirm(code: String) = mockMvc.perform(
                    post("/api/account/email/confirmation")
                        .with(csrf())
                        .header("Authorization", "Bearer ${session.response.accessToken}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ConfirmEmailChangeRequest(code))),
                )
                fun email() = objectMapper.readValue(
                    mockMvc.perform(get("/api/account/email").header("Authorization", "Bearer ${session.response.accessToken}"))
                        .andExpect(status().isOk).andReturn().response.contentAsString,
                    EmailResponse::class.java,
                )

                request("new@example.com", "wrong-password").andExpect(status().isUnauthorized)
                // Another account's address is not said to be one: the change waits, and cannot be confirmed.
                val taken = objectMapper.readValue(
                    request("OtherMail@example.com", "tricycle-harbor-42").andExpect(status().isOk).andReturn().response.contentAsString,
                    EmailResponse::class.java,
                )
                taken.pendingEmail shouldBe "othermail@example.com"
                confirm(taken.verificationCode.shouldNotBeNull()).andExpect(status().isBadRequest)
                email().email shouldBe "mailuser@example.com"
                request("mailuser@example.com", "tricycle-harbor-42").andExpect(status().isBadRequest)
                request("not-an-address", "tricycle-harbor-42").andExpect(status().isBadRequest)
                val started = objectMapper.readValue(
                    request(" New@Example.com ", "tricycle-harbor-42").andExpect(status().isOk).andReturn().response.contentAsString,
                    EmailResponse::class.java,
                )
                started.email shouldBe "mailuser@example.com"
                started.pendingEmail shouldBe "new@example.com"
                val code = started.verificationCode.shouldNotBeNull()

                // Until confirmed, the old address still signs in and the new one does not.
                email() shouldBe EmailResponse("mailuser@example.com", "new@example.com")
                postJson("/auth/login", LoginRequest("new@example.com", "tricycle-harbor-42"), HttpStatus.UNAUTHORIZED)
                postJson("/auth/login", LoginRequest("mailuser@example.com", "tricycle-harbor-42"), HttpStatus.OK)
                // The code of a change does not confirm a new account.
                postJson("/auth/verify-email", VerifyEmailRequest("mailuser", code), HttpStatus.BAD_REQUEST)

                confirm("WRONG-CODE").andExpect(status().isBadRequest)
                confirm(code.lowercase()).andExpect(status().isOk)
                    .andExpect { it.response.contentAsString shouldBe """{"email":"new@example.com","pendingEmail":null,"verificationCode":null}""" }
                email() shouldBe EmailResponse("new@example.com")
                postJson("/auth/login", LoginRequest("new@example.com", "tricycle-harbor-42"), HttpStatus.OK)
                postJson("/auth/login", LoginRequest("mailuser@example.com", "tricycle-harbor-42"), HttpStatus.UNAUTHORIZED)
                confirm(code).andExpect(status().isBadRequest)
            }

            then("the link from the email confirms it without signing in, and a change can be given up") {
                val session = register("linkuser")
                fun request(email: String) = objectMapper.readValue(
                    mockMvc.perform(
                        put("/api/account/email")
                            .with(csrf())
                            .header("Authorization", "Bearer ${session.response.accessToken}")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(ChangeEmailRequest(email, "tricycle-harbor-42"))),
                    ).andExpect(status().isOk).andReturn().response.contentAsString,
                    EmailResponse::class.java,
                ).verificationCode.shouldNotBeNull()

                val first = request("first@example.com")
                // Asking again replaces the address and its code.
                val second = request("second@example.com")
                postJson("/auth/confirm-email", ConfirmEmailLinkRequest("linkuser", first), HttpStatus.BAD_REQUEST)
                val confirmed = postJson("/auth/confirm-email", ConfirmEmailLinkRequest("LinkUser", second), HttpStatus.OK)
                confirmed.response.getCookie(AuthCookieService.REFRESH_COOKIE) shouldBe null
                userRepository.findByUsernameIgnoreCase("linkuser")!!.email shouldBe "second@example.com"

                val third = request("third@example.com")
                mockMvc.perform(
                    delete("/api/account/email/pending")
                        .with(csrf())
                        .header("Authorization", "Bearer ${session.response.accessToken}"),
                ).andExpect(status().isOk)
                postJson("/auth/confirm-email", ConfirmEmailLinkRequest("linkuser", third), HttpStatus.BAD_REQUEST)
                userRepository.findByUsernameIgnoreCase("linkuser")!!.email shouldBe "second@example.com"
            }

            then("another account taking the address before the code is confirmed stops the change") {
                val session = register("slowuser")
                val code = objectMapper.readValue(
                    mockMvc.perform(
                        put("/api/account/email")
                            .with(csrf())
                            .header("Authorization", "Bearer ${session.response.accessToken}")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(ChangeEmailRequest("fastuser@example.com", "tricycle-harbor-42"))),
                    ).andExpect(status().isOk).andReturn().response.contentAsString,
                    EmailResponse::class.java,
                ).verificationCode.shouldNotBeNull()
                register("fastuser")

                postJson("/auth/confirm-email", ConfirmEmailLinkRequest("slowuser", code), HttpStatus.BAD_REQUEST)
                userRepository.findByUsernameIgnoreCase("slowuser")!!.email shouldBe "slowuser@example.com"
            }
        }

        given("a forgotten password") {
            fun reset(login: String) = objectMapper.readValue(
                postJson("/auth/password-reset", PasswordResetRequest(login), HttpStatus.ACCEPTED).response.contentAsString,
                PasswordResetResponse::class.java,
            ).verificationCode

            then("the code from the email sets a new one, ends the other sessions and signs in once") {
                val session = register("forgetful")
                val code = reset("Forgetful@Example.com").shouldNotBeNull()
                // An address change waiting at the same time keeps its own code.
                val change = objectMapper.readValue(
                    mockMvc.perform(
                        put("/api/account/email")
                            .with(csrf())
                            .header("Authorization", "Bearer ${session.response.accessToken}")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(ChangeEmailRequest("moved@example.com", "tricycle-harbor-42"))),
                    ).andExpect(status().isOk).andReturn().response.contentAsString,
                    EmailResponse::class.java,
                ).verificationCode.shouldNotBeNull()

                postJson("/auth/password-reset/confirm", ConfirmPasswordResetRequest("forgetful", code, "short"), HttpStatus.BAD_REQUEST)
                postJson("/auth/password-reset/confirm", ConfirmPasswordResetRequest("forgetful", change, "newpassword1"), HttpStatus.BAD_REQUEST)
                val result = postJson("/auth/password-reset/confirm", ConfirmPasswordResetRequest("forgetful", code.lowercase(), "newpassword1"), HttpStatus.OK)
                authResponse(result).accessToken.isNotBlank().shouldBeTrue()
                refreshCookie(result)

                hello(session.response.accessToken).andExpect(status().isUnauthorized)
                postWithCookie("/auth/refresh", session.refreshCookie, HttpStatus.UNAUTHORIZED, csrf())
                postJson("/auth/login", LoginRequest("forgetful", "tricycle-harbor-42"), HttpStatus.UNAUTHORIZED)
                postJson("/auth/login", LoginRequest("forgetful", "newpassword1"), HttpStatus.OK)
                postJson("/auth/password-reset/confirm", ConfirmPasswordResetRequest("forgetful", code, "another123"), HttpStatus.BAD_REQUEST)
                postJson("/auth/confirm-email", ConfirmEmailLinkRequest("forgetful", change), HttpStatus.OK)
            }

            then("an unknown account gets the same answer and nothing to confirm") {
                reset("nobody") shouldBe null
                reset("nobody@example.com") shouldBe null
                postJson("/auth/password-reset/confirm", ConfirmPasswordResetRequest("nobody", "AAAA-AAAA", "newpassword1"), HttpStatus.BAD_REQUEST)
            }

            then("a few wrong codes use the code up, and asking again replaces it") {
                register("guesser")
                val first = reset("guesser").shouldNotBeNull()
                val second = reset("guesser").shouldNotBeNull()
                postJson("/auth/password-reset/confirm", ConfirmPasswordResetRequest("guesser", first, "newpassword1"), HttpStatus.BAD_REQUEST)
                repeat(4) { postJson("/auth/password-reset/confirm", ConfirmPasswordResetRequest("guesser", "AAAA-AAAA", "newpassword1"), HttpStatus.BAD_REQUEST) }
                postJson("/auth/password-reset/confirm", ConfirmPasswordResetRequest("guesser", second, "newpassword1"), HttpStatus.BAD_REQUEST)
                postJson("/auth/login", LoginRequest("guesser", "tricycle-harbor-42"), HttpStatus.OK)
            }

            then("resetting proves the address of an account that had not confirmed it yet") {
                postJson(
                    "/auth/register",
                    RegisterRequest("unconfirmed", "unconfirmed@example.com", "tricycle-harbor-42", acceptedTerms = true),
                    HttpStatus.CREATED,
                )
                val code = reset("unconfirmed").shouldNotBeNull()
                postJson("/auth/password-reset/confirm", ConfirmPasswordResetRequest("unconfirmed", code, "newpassword1"), HttpStatus.OK)
                userRepository.findByUsernameIgnoreCase("unconfirmed")!!.emailVerified.shouldBeTrue()
                postJson("/auth/login", LoginRequest("unconfirmed", "newpassword1"), HttpStatus.OK)
            }
        }

        given("a deleted account") {
            then("its still unexpired access token is rejected") {
                val session = register("deleteduser")
                mockMvc.perform(
                    delete("/api/account")
                        .with(csrf())
                        .header("Authorization", "Bearer ${session.response.accessToken}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(DeleteAccountRequest("tricycle-harbor-42"))),
                ).andExpect(status().isNoContent)

                hello(session.response.accessToken).andExpect(status().isUnauthorized)
            }
        }
    }

    /** Registers and confirms an account, which signs it in. */
    private fun register(username: String): AuthSession {
        val registered = postJson(
            "/auth/register",
            RegisterRequest(username, "$username@example.com", "tricycle-harbor-42", acceptedTerms = true),
            HttpStatus.CREATED,
        )
        val code = verification(registered).verificationCode.shouldNotBeNull()
        val result = postJson("/auth/verify-email", VerifyEmailRequest(username, code), HttpStatus.OK)
        return AuthSession(authResponse(result), refreshCookie(result))
    }

    private fun verification(result: MvcResult): EmailVerificationResponse =
        objectMapper.readValue(result.response.contentAsString, EmailVerificationResponse::class.java)

    private fun hello(accessToken: String) =
        mockMvc.perform(get("/api/hello").header("Authorization", "Bearer $accessToken"))

    private fun authResponse(result: MvcResult): AuthResponse =
        objectMapper.readValue(result.response.contentAsString, AuthResponse::class.java)

    private fun refreshCookie(result: MvcResult): Cookie =
        result.response.getCookie(AuthCookieService.REFRESH_COOKIE).shouldNotBeNull()

    private fun postJson(path: String, body: Any, expectedStatus: HttpStatus): MvcResult =
        mockMvc.perform(
            post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))
        ).andExpect(status().`is`(expectedStatus.value())).andReturn()

    private fun postJsonWith(path: String, body: Any, cookie: Cookie, expectedStatus: HttpStatus): MvcResult =
        mockMvc.perform(
            post(path)
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))
        ).andExpect(status().`is`(expectedStatus.value())).andReturn()

    private fun postWithCookie(
        path: String,
        cookie: Cookie,
        expectedStatus: HttpStatus,
        requestPostProcessor: RequestPostProcessor? = null,
    ): MvcResult =
        mockMvc.perform(
            post(path).cookie(cookie).let { request ->
                requestPostProcessor?.let(request::with) ?: request
            }
        )
            .andExpect(status().`is`(expectedStatus.value()))
            .andReturn()
}
