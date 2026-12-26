package catalog.web

import catalog.domain.model.StockReservationResult
import catalog.domain.model.ValidatedProduct
import catalog.common.enums.ProductStatus
import catalog.domain.service.InternalProductValidationService
import catalog.exception.CatalogDependencyException
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.InvalidProductCommandException
import catalog.exception.ProductAccessDeniedException
import catalog.exception.ProductArchivedException
import catalog.exception.ProductNotFoundException
import catalog.exception.ProductStockConflictException
import catalog.exception.SellerShopUnavailableException
import catalog.web.controller.InternalProductsController
import catalog.web.exception.GlobalExceptionHandler
import catalog.web.security.JwtAuthenticationFilter
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import jakarta.servlet.FilterChain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.dao.DataRetrievalFailureException
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.client.RestClientException
import java.time.Instant
import java.util.Date
import java.util.UUID

class CatalogWebCoverageTest {
    private val secret = "marketplace-auth-default-secret-key-for-development-32bytes!"
    private val request = MockHttpServletRequest("POST", "/internal/products/validate-batch")

    @Test
    @DisplayName("Внутренний контроллер проверяет токен и разбирает тело")
    fun internalControllerGuardsTokenAndBody() {
        val validation = mock(InternalProductValidationService::class.java)
        val productId = UUID.randomUUID()
        `when`(validation.validateBatch(listOf(productId))).thenReturn(
            listOf(ValidatedProduct(productId, UUID.randomUUID(), "Shop", "Item", 10, 1, ProductStatus.ACTIVE, true, null)),
        )
        `when`(validation.reserveStock(org.mockito.ArgumentMatchers.anyList())).thenReturn(
            listOf(StockReservationResult(productId, 0, ProductStatus.HIDDEN)),
        )
        val controller = InternalProductsController(validation, "secret")
        assertEquals(403, controller.validateBatch(null, InternalProductsController.ValidateBatchRequest(listOf(productId)), request).statusCode.value())
        assertEquals(403, controller.validateBatch("wrong", InternalProductsController.ValidateBatchRequest(listOf(productId)), request).statusCode.value())
        assertEquals(200, controller.validateBatch("secret", InternalProductsController.ValidateBatchRequest(listOf(productId)), request).statusCode.value())
        org.junit.jupiter.api.Assertions.assertThrows(InvalidCatalogQueryException::class.java) {
            controller.validateBatch("secret", InternalProductsController.ValidateBatchRequest(null), request)
        }
        org.junit.jupiter.api.Assertions.assertThrows(InvalidCatalogQueryException::class.java) {
            controller.validateBatch("secret", InternalProductsController.ValidateBatchRequest(listOf(null)), request)
        }
        assertEquals(200, controller.reserveStock("secret", InternalProductsController.StockAdjustmentRequest(listOf(InternalProductsController.StockAdjustmentEntry(productId, 1))), request).statusCode.value())
        `when`(validation.reserveStock(org.mockito.ArgumentMatchers.anyList())).thenThrow(ProductStockConflictException("нет остатка"))
        assertEquals(409, controller.reserveStock("secret", InternalProductsController.StockAdjustmentRequest(listOf(InternalProductsController.StockAdjustmentEntry(productId, 1))), request).statusCode.value())
        org.junit.jupiter.api.Assertions.assertThrows(InvalidCatalogQueryException::class.java) {
            controller.reserveStock("secret", InternalProductsController.StockAdjustmentRequest(null), request)
        }
        org.junit.jupiter.api.Assertions.assertThrows(InvalidCatalogQueryException::class.java) {
            controller.releaseStock("secret", InternalProductsController.StockAdjustmentRequest(listOf(null)), request)
        }
        org.junit.jupiter.api.Assertions.assertThrows(InvalidCatalogQueryException::class.java) {
            controller.releaseStock("secret", InternalProductsController.StockAdjustmentRequest(listOf(InternalProductsController.StockAdjustmentEntry(null, 1))), request)
        }
        org.junit.jupiter.api.Assertions.assertThrows(InvalidCatalogQueryException::class.java) {
            controller.releaseStock("secret", InternalProductsController.StockAdjustmentRequest(listOf(InternalProductsController.StockAdjustmentEntry(productId, null))), request)
        }
        val blank = InternalProductsController(validation, " ")
        assertEquals(403, blank.releaseStock("secret", InternalProductsController.StockAdjustmentRequest(emptyList()), request).statusCode.value())
    }

    @Test
    @DisplayName("Catalog problem+json и JWT-фильтр")
    fun mapsErrorsAndJwt() {
        val handler = GlobalExceptionHandler()
        assertEquals(400, handler.handleBadRequest(InvalidCatalogQueryException("bad"), request).statusCode.value())
        assertEquals(400, handler.handleBadRequest(HttpMessageNotReadableException("bad", org.springframework.mock.http.MockHttpInputMessage(ByteArray(0))), request).statusCode.value())
        assertEquals(404, handler.handleNotFound(ProductNotFoundException(), request).statusCode.value())
        assertEquals(503, handler.handleUnavailable(DataRetrievalFailureException("db"), request).statusCode.value())
        assertEquals(503, handler.handleUnavailable(RestClientException("down"), request).statusCode.value())
        assertEquals(503, handler.handleUnavailable(SellerShopUnavailableException(IllegalStateException("x")), request).statusCode.value())
        assertEquals(503, handler.handleUnavailable(CatalogDependencyException("dep"), request).statusCode.value())
        assertEquals(403, handler.forbidden(ProductAccessDeniedException(), request).statusCode.value())
        assertEquals(422, handler.invalidProduct(InvalidProductCommandException("bad"), request).statusCode.value())
        assertEquals(409, handler.conflict(ProductArchivedException(), request).statusCode.value())
        assertEquals(409, handler.conflict(ProductStockConflictException("stock"), request).statusCode.value())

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
        run("Bearer broken")
        assertNull(SecurityContextHolder.getContext().authentication)
    }

    private fun token(role: String): String = Jwts.builder()
        .subject(UUID.randomUUID().toString())
        .issuer("marketplace_auth")
        .claim("role", role)
        .claim("token_use", "ACCESS")
        .expiration(Date.from(Instant.now().plusSeconds(600)))
        .signWith(Keys.hmacShaKeyFor(secret.toByteArray()))
        .compact()
}
