package catalog.web.controller

import catalog.common.enums.ProductStatus
import catalog.domain.model.StockAdjustmentItem
import catalog.domain.service.InternalProductValidationService
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.ProductStockConflictException
import catalog.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.Hidden
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** Служебная пакетная валидация товаров и управление резервами остатка для Commerce Service. */
@Hidden
@RestController
@RequestMapping("/internal/products")
class InternalProductsController(
    private val validation: InternalProductValidationService,
    @param:Value("\${catalog.commerce.internal-token:}") private val token: String,
) {
    @PostMapping(
        "/validate-batch",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun validateBatch(
        @RequestHeader("X-Internal-Token", required = false) supplied: String?,
        @RequestBody body: ValidateBatchRequest,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        unauthorizedResponse(supplied, request)?.let { return it }
        val rawIds = body.productIds ?: throw InvalidCatalogQueryException("Field productIds is required")
        val ids = rawIds.map { it ?: throw InvalidCatalogQueryException("productIds must not contain null") }
        val items = validation.validateBatch(ids).map {
            ValidatedProductResponse(
                productId = it.productId,
                sellerId = it.sellerId,
                companyName = it.companyName,
                title = it.title,
                price = it.price,
                stock = it.stock,
                status = it.status,
                available = it.available,
                imageMediaId = it.imageMediaId,
            )
        }
        return ResponseEntity.ok(ValidateBatchResponse(items))
    }

    @PostMapping(
        "/reserve-stock",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun reserveStock(
        @RequestHeader("X-Internal-Token", required = false) supplied: String?,
        @RequestBody body: StockAdjustmentRequest,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        unauthorizedResponse(supplied, request)?.let { return it }
        val items = parseStockItems(body)
        return try {
            val reserved = validation.reserveStock(items).map {
                ReservedStockItemResponse(it.productId, it.remainingStock, it.status)
            }
            ResponseEntity.ok(ReserveStockResponse(reserved))
        } catch (ex: ProductStockConflictException) {
            ResponseEntity.status(409).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
                ProblemResponse(
                    type = "about:blank",
                    title = "Conflict",
                    status = 409,
                    detail = ex.message ?: "Insufficient stock",
                    instance = request.requestURI,
                    timestamp = Instant.now(),
                ),
            )
        }
    }

    @PostMapping(
        "/release-stock",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun releaseStock(
        @RequestHeader("X-Internal-Token", required = false) supplied: String?,
        @RequestBody body: StockAdjustmentRequest,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        unauthorizedResponse(supplied, request)?.let { return it }
        val items = parseStockItems(body)
        validation.releaseStock(items)
        return ResponseEntity.noContent().build<Void>()
    }

    private fun parseStockItems(body: StockAdjustmentRequest): List<StockAdjustmentItem> {
        val raw = body.items ?: throw InvalidCatalogQueryException("Field items is required")
        return raw.map { entry ->
            val productId = entry?.productId ?: throw InvalidCatalogQueryException("Item productId is required")
            val quantity = entry.quantity ?: throw InvalidCatalogQueryException("Item quantity is required")
            StockAdjustmentItem(productId = productId, quantity = quantity)
        }
    }

    private fun unauthorizedResponse(supplied: String?, request: HttpServletRequest): ResponseEntity<ProblemResponse>? {
        if (token.isNotBlank() && supplied != null && MessageDigest.isEqual(token.toByteArray(), supplied.toByteArray())) {
            return null
        }
        return ResponseEntity.status(403).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
            ProblemResponse(
                type = "about:blank",
                title = "Forbidden",
                status = 403,
                detail = "Internal service token required",
                instance = request.requestURI,
                timestamp = Instant.now(),
            ),
        )
    }

    data class ValidateBatchRequest(val productIds: List<UUID?>? = null)

    data class ValidateBatchResponse(val items: List<ValidatedProductResponse>)

    data class ValidatedProductResponse(
        val productId: UUID,
        val sellerId: UUID,
        val companyName: String?,
        val title: String,
        val price: Long,
        val stock: Int,
        val status: ProductStatus,
        val available: Boolean,
        val imageMediaId: UUID?,
    )

    data class StockAdjustmentEntry(val productId: UUID? = null, val quantity: Int? = null)

    data class StockAdjustmentRequest(val items: List<StockAdjustmentEntry?>? = null)

    data class ReservedStockItemResponse(
        val productId: UUID,
        val remainingStock: Int,
        val status: ProductStatus,
    )

    data class ReserveStockResponse(val items: List<ReservedStockItemResponse>)
}
