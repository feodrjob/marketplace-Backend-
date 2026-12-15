package commerce.web.controller

import commerce.domain.model.CommerceActor
import commerce.domain.service.CheckoutService
import commerce.domain.service.OrderService
import commerce.web.dto.CheckoutRequest
import commerce.web.dto.CheckoutResponse
import commerce.web.dto.OrderPageResponse
import commerce.web.dto.OrderResponse
import commerce.web.mapper.CommerceDtoMapper
import commerce.web.mapper.CommerceQueryMapper
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/orders", produces = ["application/json"])
@Tag(name = "Orders", description = "US-5.3, US-6.1, US-6.2: Чекаут, история и отмена заказов покупателя")
@SecurityRequirement(name = "bearerAuth")
class OrderController(
    private val checkoutService: CheckoutService,
    private val orderService: OrderService,
    private val mapper: CommerceDtoMapper,
    private val queryMapper: CommerceQueryMapper,
) {
    @PostMapping("/checkout")
    @Operation(operationId = "checkoutOrders", summary = "Оформить заказ из корзины")
    fun checkoutOrders(
        @AuthenticationPrincipal actor: CommerceActor,
        @RequestHeader("Idempotency-Key", required = false) rawKey: String?,
        @RequestBody(required = false) body: CheckoutRequest?,
    ): ResponseEntity<CheckoutResponse> {
        val key = queryMapper.requireIdempotencyKey(rawKey)
        val result = checkoutService.checkout(actor.id, key, body?.expectedTotalAmount)
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toCheckoutResponse(result))
    }

    @GetMapping
    @Operation(operationId = "listBuyerOrders", summary = "Получить историю своих заказов")
    fun listBuyerOrders(
        @AuthenticationPrincipal actor: CommerceActor,
        request: HttpServletRequest,
    ): OrderPageResponse {
        val query = queryMapper.buyerOrderQuery(request)
        return mapper.toOrderPageResponse(orderService.listBuyerOrders(actor.id, query))
    }

    @GetMapping("/{id}")
    @Operation(operationId = "getBuyerOrder", summary = "Получить детали своего заказа")
    fun getBuyerOrder(
        @AuthenticationPrincipal actor: CommerceActor,
        @PathVariable id: UUID,
    ): OrderResponse = mapper.toOrderResponse(orderService.getBuyerOrder(actor.id, id))

    @PostMapping("/{id}/cancel")
    @Operation(operationId = "cancelBuyerOrder", summary = "Отменить свой заказ и вернуть бонусы")
    fun cancelBuyerOrder(
        @AuthenticationPrincipal actor: CommerceActor,
        @PathVariable id: UUID,
    ): OrderResponse = mapper.toOrderResponse(orderService.cancelOrder(actor.id, id))
}
