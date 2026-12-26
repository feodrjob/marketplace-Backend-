package commerce

import commerce.common.enums.CommerceRole
import commerce.domain.model.CommerceActor
import commerce.domain.service.WalletService
import commerce.exception.InvalidCommerceQueryException
import commerce.web.controller.WalletController
import commerce.web.dto.SelfTopUpWalletRequest
import commerce.web.dto.TopUpWalletRequest
import commerce.web.dto.WalletTopUpResponse
import commerce.web.mapper.CommerceDtoMapper
import commerce.web.mapper.CommerceQueryMapper
import commerce.web.security.JwtAuthenticationFilter
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import jakarta.servlet.FilterChain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import java.time.Instant
import java.util.Date
import java.util.UUID

class CommerceBranchCoverageTest {
    private val secret = "marketplace-auth-default-secret-key-for-development-32bytes!"

    @Test
    @DisplayName("JWT, problem+json и пополнение без суммы закрывают оставшиеся ветки commerce")
    fun coversJwtProblemsAndWalletAmount() {
        val filter = JwtAuthenticationFilter(secret)
        val chain = FilterChain { _, _ -> }
        fun run(header: String?) {
            SecurityContextHolder.clearContext()
            val req = MockHttpServletRequest()
            if (header != null) req.addHeader("Authorization", header)
            filter.doFilter(req, MockHttpServletResponse(), chain)
        }
        run("Basic abc")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token(null)}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_BUYER", expiration = false)}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_BUYER", subject = "not-a-uuid")}")
        assertNull(SecurityContextHolder.getContext().authentication)
        run("Bearer ${token("ROLE_ADMIN")}")
        assertEquals(true, SecurityContextHolder.getContext().authentication != null)

        val mapper = CommerceQueryMapper()
        val badPage = MockHttpServletRequest().apply { addParameter("page", "x") }
        org.junit.jupiter.api.Assertions.assertThrows(InvalidCommerceQueryException::class.java) { mapper.buyerOrderQuery(badPage) }
        val badSize = MockHttpServletRequest().apply { addParameter("size", "0") }
        org.junit.jupiter.api.Assertions.assertThrows(InvalidCommerceQueryException::class.java) { mapper.buyerOrderQuery(badSize) }
        val sellerAmountAsc = MockHttpServletRequest().apply { addParameter("sort", "totalAmount,asc") }
        org.junit.jupiter.api.Assertions.assertThrows(InvalidCommerceQueryException::class.java) { mapper.sellerOrderQuery(sellerAmountAsc) }

        val wallets = mock(WalletService::class.java)
        val dto = mock(CommerceDtoMapper::class.java)
        val actor = CommerceActor(UUID.fromString("00000000-0000-0000-0000-000000000020"), CommerceRole.BUYER)
        val key = UUID.randomUUID().toString()
        val topUp = mock(commerce.domain.model.WalletTopUpResult::class.java)
        `when`(wallets.selfTopUp(actor.id, key, -1L, commerce.common.enums.TopUpMethod.FAKE_SBP)).thenReturn(topUp)
        `when`(dto.toWalletTopUpResponse(topUp)).thenReturn(mock(WalletTopUpResponse::class.java))
        val controller = WalletController(wallets, dto, mapper)
        controller.topUpOwnWallet(actor, key, SelfTopUpWalletRequest(amount = null, method = commerce.common.enums.TopUpMethod.FAKE_SBP))
        val admin = CommerceActor(UUID.fromString("00000000-0000-0000-0000-000000000099"), CommerceRole.ADMIN)
        `when`(wallets.adminTopUp(admin.id, actor.id, key, -1L, null)).thenReturn(topUp)
        controller.topUpWallet(admin, actor.id, key, TopUpWalletRequest(amount = null, reason = null))
    }

    private fun token(
        role: String?,
        subject: String = UUID.randomUUID().toString(),
        expiration: Boolean = true,
    ): String {
        val builder = Jwts.builder()
            .subject(subject)
            .issuer("marketplace_auth")
            .claim("token_use", "ACCESS")
        if (role != null) builder.claim("role", role)
        if (expiration) builder.expiration(Date.from(Instant.now().plusSeconds(600)))
        return builder.signWith(Keys.hmacShaKeyFor(secret.toByteArray())).compact()
    }
}
