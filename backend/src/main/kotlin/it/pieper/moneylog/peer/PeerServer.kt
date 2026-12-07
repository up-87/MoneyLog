package it.pieper.moneylog.peer

import it.pieper.loglib.federation.Federation
import it.pieper.loglib.peer.PeerSignature
import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.apache.catalina.connector.Connector
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServerFactoryCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.util.UrlPathHelper
import java.io.ByteArrayInputStream

/** The second, internal port, opened only while there is a federation. */
@Component
class PeerConnector(private val properties: FederationProperties) : WebServerFactoryCustomizer<TomcatServletWebServerFactory> {
    override fun customize(factory: TomcatServletWebServerFactory) {
        if (properties.enabled) factory.addAdditionalConnectors(Connector().apply { port = properties.port })
    }
}

/**
 * Keeps the two ports apart before anything else sees a request: the members' paths only on the
 * internal port and only signed by a member, for this app, nothing else there. Either way a
 * stranger finds nothing. The member that sent a request is [SENDER] for the controllers.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class PeerPortGuard(private val properties: FederationProperties) : OncePerRequestFilter() {
    private val paths = UrlPathHelper().apply { setUrlDecode(true) }

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        // Decoded, as the controllers match it: /%70eer/ is /peer/ too.
        val peerPath = paths.getPathWithinApplication(request).startsWith("/peer/")
        val peerPort = properties.enabled && request.localPort == properties.port
        if (peerPath != peerPort) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND)
            return
        }
        if (!peerPort) {
            chain.doFilter(request, response)
            return
        }
        // No event batch comes near a megabyte; more is not read at all.
        val body = request.inputStream.readNBytes(MAX_BODY_BYTES + 1)
        if (body.size > MAX_BODY_BYTES) {
            response.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE)
            return
        }
        // As sent, query and all: that is what the member signed.
        val path = request.requestURI.removePrefix(request.contextPath) + (request.queryString?.let { "?$it" } ?: "")
        val sender = properties.verify(
            request.getHeader(Federation.SENDER_HEADER), request.method, path,
            request.getHeader(PeerSignature.TIMESTAMP_HEADER)?.toLongOrNull(), body, request.getHeader(PeerSignature.SIGNATURE_HEADER),
        )
        if (sender == null) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED)
            return
        }
        request.setAttribute(SENDER, sender)
        chain.doFilter(ReadBody(request, body), response)
    }

    // Errors on the internal port are rendered by the main port's rules; nothing to check twice.
    override fun shouldNotFilterErrorDispatch() = true

    companion object {
        /** The request attribute naming the member that sent a signed request. */
        const val SENDER = "moneylog.federation.sender"
        private const val MAX_BODY_BYTES = 1_048_576
    }

    /** The request with its body read once for the signature, readable again for the controller. */
    private class ReadBody(request: HttpServletRequest, private val body: ByteArray) : HttpServletRequestWrapper(request) {
        override fun getInputStream(): ServletInputStream {
            val bytes = ByteArrayInputStream(body)
            return object : ServletInputStream() {
                override fun read() = bytes.read()
                override fun read(b: ByteArray, off: Int, len: Int) = bytes.read(b, off, len)
                override fun isFinished() = bytes.available() == 0
                override fun isReady() = true
                override fun setReadListener(listener: ReadListener) = throw UnsupportedOperationException()
            }
        }

        override fun getContentLength() = body.size

        override fun getContentLengthLong() = body.size.toLong()
    }
}

/** On the internal port the signature is the whole authentication: no sessions, no CSRF tokens. */
@Configuration
class PeerSecurityConfiguration(private val properties: FederationProperties) {
    @Bean
    @Order(1)
    fun peerFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .securityMatcher { properties.enabled && it.localPort == properties.port }
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests { it.anyRequest().permitAll() }
        return http.build()
    }
}
