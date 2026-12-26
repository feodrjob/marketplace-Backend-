package media.web

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import jakarta.servlet.FilterChain
import media.exception.MediaError
import media.exception.MediaException
import media.web.exception.GlobalExceptionHandler
import media.web.security.JwtAuthenticationFilter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.dao.DataRetrievalFailureException
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.HttpMediaTypeNotSupportedException
import java.time.Instant
import java.util.Date
import java.util.UUID

class MediaWebCoverageTest {
    private val secret = "marketplace-auth-default-secret-key-for-development-32bytes!"
    private val handler = GlobalExceptionHandler()
    private val request = MockHttpServletRequest("GET", "/api/v1/media/1")

    @Test
    @DisplayName("Media problem+json покрывает все коды ошибок")
    fun mapsEveryMediaError() {
        for (error in MediaError.entries) {
            val status = handler.handleMedia(MediaException(error, error.name), request).statusCode.value()
            assertEquals(true, status in 400..503)
        }
        assertEquals(400, handler.handleBadRequest(HttpMessageNotReadableException("bad", org.springframework.mock.http.MockHttpInputMessage(ByteArray(0))), request).statusCode.value())
        assertEquals(415, handler.handleContentType(request).statusCode.value())
        assertEquals(503, handler.handleDatabase(request).statusCode.value())
        DataRetrievalFailureException("db")
        HttpMediaTypeNotSupportedException("text/plain")
    }

    @Test
    @DisplayName("JWT-фильтр Media принимает роли и сбрасывает битый токен")
    fun jwtFilterAcceptsRolesAndClearsInvalidTokens() {
        val filter = JwtAuthenticationFilter(secret)
        val chain = FilterChain { _, _ -> }
        fun run(header: String?) {
            SecurityContextHolder.clearContext()
            val req = MockHttpServletRequest()
            if (header != null) req.addHeader("Authorization", header)
            filter.doFilter(req, MockHttpServletResponse(), chain)
        }
        run(null)
        run("Basic abc")
        run("Bearer ${token("ROLE_BUYER")}")
        assertEquals(true, SecurityContextHolder.getContext().authentication != null)
        run("Bearer ${token("ROLE_SELLER")}")
        run("Bearer ${token("ROLE_ADMIN")}")
        run("Bearer ${token("ROLE_GUEST")}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_BUYER", use = "REFRESH")}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer broken")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_BUYER", subject = "not-a-uuid")}")
        assertNull(SecurityContextHolder.getContext().authentication)
    }

    private fun token(role: String, use: String = "ACCESS", subject: String = UUID.randomUUID().toString()): String =
        Jwts.builder()
            .subject(subject)
            .issuer("marketplace_auth")
            .claim("role", role)
            .claim("token_use", use)
            .expiration(Date.from(Instant.now().plusSeconds(600)))
            .signWith(Keys.hmacShaKeyFor(secret.toByteArray()))
            .compact()
}
