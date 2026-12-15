package catalog.web.controller

import catalog.common.enums.ProductStatus
import catalog.domain.service.InternalProductValidationService
import catalog.exception.InvalidCatalogQueryException
import catalog.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.Hidden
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

/** Служебная пакетная валидация товаров для Commerce Service. */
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
    ): ResponseEntity<*> {
        if (token.isBlank() || supplied == null || !MessageDigest.isEqual(token.toByteArray(), supplied.toByteArray())) {
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
                ProblemResponse(
                    type = "about:blank",
                    title = "Forbidden",
                    status = 403,
                    detail = "Internal service token required",
                    instance = "/internal/products/validate-batch",
                    timestamp = Instant.now(),
                ),
            )
        }
        val rawIds = body.productIds ?: throw InvalidCatalogQueryException("Field productIds is required")
        val ids = rawIds.map { it ?: throw InvalidCatalogQueryException("productIds must not contain null") }
        val items = validation.validateBatch(ids).map {
            ValidatedProductResponse(
                productId = it.productId,
                sellerId = it.sellerId,
                companyName = it.companyName,
                title = it.title,
                price = it.price,
                status = it.status,
                available = it.available,
                imageMediaId = it.imageMediaId,
            )
        }
        return ResponseEntity.ok(ValidateBatchResponse(items))
    }

    data class ValidateBatchRequest(val productIds: List<UUID?>? = null)

    data class ValidateBatchResponse(val items: List<ValidatedProductResponse>)

    data class ValidatedProductResponse(
        val productId: UUID,
        val sellerId: UUID,
        val companyName: String?,
        val title: String,
        val price: Long,
        val status: ProductStatus,
        val available: Boolean,
        val imageMediaId: UUID?,
    )
}
