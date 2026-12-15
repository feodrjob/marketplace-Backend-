package commerce.web.controller

import commerce.domain.service.OrderService
import commerce.exception.InvalidCommerceQueryException
import commerce.web.dto.OrderPageResponse
import commerce.web.dto.OrderResponse
import commerce.web.dto.UpdateOrderStatusRequest
import commerce.web.mapper.CommerceDtoMapper
import commerce.web.mapper.CommerceQueryMapper
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/admin/orders", produces = ["application/json"])
@Tag(name = "Admin Orders", description = "US-6.3: Просмотр и управление всеми заказами (ROLE_ADMIN)")
@SecurityRequirement(name = "bearerAuth")
class AdminOrderController(
    private val orderService: OrderService,
    private val mapper: CommerceDtoMapper,
    private val queryMapper: CommerceQueryMapper,
) {
    @GetMapping
    @Operation(operationId = "listAdminOrders", summary = "Получить список всех заказов маркетплейса (Admin)")
    fun listAdminOrders(request: HttpServletRequest): OrderPageResponse {
        val query = queryMapper.adminOrderQuery(request)
        return mapper.toOrderPageResponse(orderService.listAdminOrders(query))
    }

    @GetMapping("/{id}")
    @Operation(operationId = "getAdminOrder", summary = "Получить детали любого заказа (Admin)")
    fun getAdminOrder(@PathVariable id: UUID): OrderResponse =
        mapper.toOrderResponse(orderService.getAdminOrder(id))

    @PatchMapping("/{id}/status", consumes = ["application/json"])
    @Operation(operationId = "updateAdminOrderStatus", summary = "Изменить статус любого заказа (Admin)")
    fun updateAdminOrderStatus(
        @PathVariable id: UUID,
        @RequestBody body: UpdateOrderStatusRequest,
    ): OrderResponse {
        val target = body.status ?: throw InvalidCommerceQueryException("Field status is required")
        return mapper.toOrderResponse(orderService.updateAdminOrderStatus(id, mapper.toDomainStatus(target)))
    }
}
