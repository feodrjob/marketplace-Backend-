package commerce.web.controller

import commerce.domain.model.CommerceActor
import commerce.domain.service.OrderService
import commerce.exception.InvalidCommerceQueryException
import commerce.web.dto.OrderPageResponse
import commerce.web.dto.OrderResponse
import commerce.web.dto.SellerOrderStatsResponse
import commerce.web.dto.UpdateOrderStatusRequest
import commerce.web.mapper.CommerceDtoMapper
import commerce.web.mapper.CommerceQueryMapper
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/seller/orders", produces = ["application/json"])
@Tag(name = "Seller Orders", description = "US-6.3: Управление заказами магазина (ROLE_SELLER)")
@SecurityRequirement(name = "bearerAuth")
class SellerOrderController(
    private val orderService: OrderService,
    private val mapper: CommerceDtoMapper,
    private val queryMapper: CommerceQueryMapper,
) {
    @GetMapping
    @Operation(operationId = "listSellerOrders", summary = "Получить список заказов своего магазина")
    fun listSellerOrders(
        @AuthenticationPrincipal actor: CommerceActor,
        request: HttpServletRequest,
    ): OrderPageResponse {
        val query = queryMapper.sellerOrderQuery(request)
        return mapper.toOrderPageResponse(orderService.listSellerOrders(actor.id, query))
    }

    @GetMapping("/stats")
    @Operation(operationId = "getSellerOrderStats", summary = "Получить статистику заказов своего магазина")
    fun getSellerOrderStats(@AuthenticationPrincipal actor: CommerceActor): SellerOrderStatsResponse =
        mapper.toSellerStatsResponse(orderService.getSellerStats(actor.id))

    @GetMapping("/{id}")
    @Operation(operationId = "getSellerOrder", summary = "Получить детали заказа своего магазина")
    fun getSellerOrder(
        @AuthenticationPrincipal actor: CommerceActor,
        @PathVariable id: UUID,
    ): OrderResponse = mapper.toOrderResponse(orderService.getSellerOrder(actor.id, id))

    @PatchMapping("/{id}/status", consumes = ["application/json"])
    @Operation(operationId = "updateSellerOrderStatus", summary = "Изменить статус заказа своего магазина")
    fun updateSellerOrderStatus(
        @AuthenticationPrincipal actor: CommerceActor,
        @PathVariable id: UUID,
        @RequestBody body: UpdateOrderStatusRequest,
    ): OrderResponse {
        val target = body.status ?: throw InvalidCommerceQueryException("Field status is required")
        return mapper.toOrderResponse(orderService.updateSellerOrderStatus(actor.id, id, mapper.toDomainStatus(target)))
    }
}
