package commerce.web

import commerce.exception.BusinessConflictException
import commerce.exception.CommerceAccessDeniedException
import commerce.exception.CommerceDependencyException
import commerce.exception.FieldValidationException
import commerce.exception.InvalidCommerceQueryException
import commerce.exception.ResourceNotFoundException
import commerce.exception.ValidationBusinessException
import commerce.web.exception.GlobalExceptionHandler
import commerce.web.security.JwtAuthenticationFilter
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import jakarta.servlet.FilterChain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.dao.DataRetrievalFailureException
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.client.RestClientException
import java.time.Instant
import java.util.Date
import java.util.UUID

class CommerceWebCoverageTest {
    private val secret = "marketplace-auth-default-secret-key-for-development-32bytes!"
    private val request = MockHttpServletRequest("GET", "/api/v1/cart")

    @Test
    @DisplayName("Commerce problem+json и JWT-фильтр")
    fun mapsErrorsAndJwt() {
        val handler = GlobalExceptionHandler()
        assertEquals(400, handler.handleBadRequest(InvalidCommerceQueryException("bad"), request).statusCode.value())
        assertEquals(400, handler.handleBadRequest(HttpMessageNotReadableException("bad", org.springframework.mock.http.MockHttpInputMessage(ByteArray(0))), request).statusCode.value())
        assertEquals(400, handler.handleBadRequest(MissingServletRequestParameterException("page", "int"), request).statusCode.value())
        assertEquals(403, handler.handleForbidden(CommerceAccessDeniedException("no"), request).statusCode.value())
        assertEquals(404, handler.handleNotFound(ResourceNotFoundException("missing"), request).statusCode.value())
        assertEquals(409, handler.handleConflict(BusinessConflictException("conflict"), request).statusCode.value())
        assertEquals(422, handler.handleFieldValidation(FieldValidationException(mapOf("q" to "bad")), request).statusCode.value())
        assertEquals(422, handler.handleValidationBusiness(ValidationBusinessException("bad"), request).statusCode.value())
        assertEquals(503, handler.handleUnavailable(DataRetrievalFailureException("db"), request).statusCode.value())
        assertEquals(503, handler.handleUnavailable(RestClientException("down"), request).statusCode.value())
        assertEquals(503, handler.handleUnavailable(CommerceDependencyException("dep"), request).statusCode.value())

        val filter = JwtAuthenticationFilter(secret)
        val chain = FilterChain { _, _ -> }
        fun run(header: String?) {
            SecurityContextHolder.clearContext()
            val req = MockHttpServletRequest()
            if (header != null) req.addHeader("Authorization", header)
            filter.doFilter(req, MockHttpServletResponse(), chain)
        }
        run(null)
        run("Bearer ${token("ROLE_BUYER")}")
        run("Bearer ${token("ROLE_SELLER")}")
        run("Bearer ${token("ROLE_ADMIN")}")
        run("Bearer ${token("ROLE_GUEST")}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_BUYER", use = "REFRESH")}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer broken")
        assertNull(SecurityContextHolder.getContext().authentication)
        MissingRequestHeaderException("Idempotency-Key", org.springframework.core.MethodParameter(CommerceWebCoverageTest::class.java.getDeclaredMethod("mapsErrorsAndJwt"), -1))
    }

    private fun token(role: String, use: String = "ACCESS"): String = Jwts.builder()
        .subject(UUID.randomUUID().toString())
        .issuer("marketplace_auth")
        .claim("role", role)
        .claim("token_use", use)
        .expiration(Date.from(Instant.now().plusSeconds(600)))
        .signWith(Keys.hmacShaKeyFor(secret.toByteArray()))
        .compact()
}
