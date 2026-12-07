package it.pieper.moneylog.config

import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jose.proc.SecurityContext
import it.pieper.moneylog.auth.security.AuthRateLimitFilter
import it.pieper.moneylog.auth.security.TokenUserValidator
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.beans.factory.ObjectProvider
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.factory.PasswordEncoderFactories
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.security.web.csrf.CookieCsrfTokenRepository

@Configuration
class SecurityConfig(
    private val environment: Environment,
    private val rateLimitFilter: ObjectProvider<AuthRateLimitFilter>,
) {
    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        val development = environment.acceptsProfiles(Profiles.of("dev"))
        val csrfRepository = CookieCsrfTokenRepository.withHttpOnlyFalse().apply {
            setCookieCustomizer {
                it.path("/")
                    .sameSite("Strict")
                    .secure(!development)
            }
        }

        http
            .csrf {
                it.csrfTokenRepository(csrfRepository)
                    .ignoringRequestMatchers("/auth/login", "/auth/register", "/auth/login/peer", "/auth/register/peer","/auth/verify-email", "/auth/verify-email/resend", "/auth/confirm-email", "/auth/password-reset", "/auth/password-reset/confirm", "/auth/setup", "/auth/logout")
            }
            .cors { }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                // The sister app's paths belong to the internal port; PeerPortGuard turns them away here already.
                it.requestMatchers("/peer/**").denyAll()
                it.requestMatchers("/", "/index.html", "/auth/**", "/public/**", "/favicon.ico").permitAll()
                // Errors keep their status; otherwise a missing public page would answer 401.
                it.requestMatchers("/error").permitAll()
                it.anyRequest().authenticated()
            }
            .oauth2ResourceServer {
                it.jwt { }
            }
            .headers {
                it.contentSecurityPolicy { csp ->
                    csp.policyDirectives(
                        if (development) DEV_CSP else PRODUCTION_CSP
                    )
                }
                it.frameOptions { frame -> frame.deny() }
                it.referrerPolicy { referrer ->
                    referrer.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)
                }
            }

        rateLimitFilter.ifAvailable {
            http.addFilterBefore(it, UsernamePasswordAuthenticationFilter::class.java)
        }

        return http.build()
    }

    @Bean
    fun passwordEncoder(): PasswordEncoder =
        PasswordEncoderFactories.createDelegatingPasswordEncoder()

    @Bean
    fun jwtEncoder(rsaKey: RSAKey): JwtEncoder =
        NimbusJwtEncoder(ImmutableJWKSet<SecurityContext>(JWKSet(rsaKey)))

    @Bean
    fun jwtDecoder(rsaKey: RSAKey, tokenUserValidator: TokenUserValidator): JwtDecoder =
        NimbusJwtDecoder.withPublicKey(rsaKey.toRSAPublicKey()).build().apply {
            setJwtValidator(DelegatingOAuth2TokenValidator(JwtValidators.createDefault(), tokenUserValidator))
        }

    companion object {
        private const val PRODUCTION_CSP =
            "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; " +
                "connect-src 'self'; object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'"
        private const val DEV_CSP =
            "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; " +
                "connect-src 'self' ws:; object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'"
    }
}
