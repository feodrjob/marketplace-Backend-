package commerce.web.controller

import commerce.domain.service.OrderService
import commerce.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.Hidden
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
@Hidden
@RestController
@RequestMapping("/internal/orders")
class InternalOrderController(
    private val orderService: OrderService,
    @param:Value("\${commerce.internal.token:}") private val token: String,
) {
    @GetMapping("/has-product/{productId}", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hasProduct(
        @PathVariable productId: UUID,
        @RequestHeader("X-Internal-Token", required = false) supplied: String?,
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
