package commerce.web.controller

import commerce.domain.service.OrderService
import commerce.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** Служебная проверка наличия товара в заказах для Catalog Service (US-3.4). */
@RestController
@RequestMapping("/internal/orders")
class InternalOrderController(
    private val orderService: OrderService,
    @param:Value("\${commerce.internal.token:}") private val token: String,
) {
    @GetMapping("/has-product/{productId}", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(operationId = "hasProductOrders", summary = "Проверить наличие товара в заказах",
        security = [SecurityRequirement(name = "internalToken")])
    @ApiResponse(responseCode = "200", description = "Признак наличия товара в заказах",
        content = [Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = Schema(implementation = HasOrdersResponse::class))])
    @ApiResponse(responseCode = "403", description = "Требуется межсервисный токен Catalog и Commerce",
        content = [Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = Schema(implementation = ProblemResponse::class))])
    fun hasProduct(
        @PathVariable productId: UUID,
        @Parameter(hidden = true) @RequestHeader("X-Internal-Token", required = false) supplied: String?,
    ): ResponseEntity<*> {
        if (token.isBlank() || supplied == null || !MessageDigest.isEqual(token.toByteArray(), supplied.toByteArray())) {
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
                ProblemResponse(
                    type = "about:blank",
                    title = "Forbidden",
                    status = 403,
                    detail = "Internal service token required",
                    instance = "/internal/orders/has-product/$productId",
                    timestamp = Instant.now(),
                ),
            )
        }
        return ResponseEntity.ok(HasOrdersResponse(orderService.hasProductOrders(productId)))
    }

    data class HasOrdersResponse(val hasOrders: Boolean)
}
