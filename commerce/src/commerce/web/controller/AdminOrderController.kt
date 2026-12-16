package commerce.web.controller

import commerce.domain.service.OrderService
import commerce.exception.InvalidCommerceQueryException
import commerce.web.dto.OrderPageResponse
import commerce.web.dto.OrderResponse
import commerce.web.dto.UpdateOrderStatusRequest
import commerce.web.mapper.CommerceDtoMapper
import commerce.web.mapper.CommerceQueryMapper
import commerce.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.enums.ParameterIn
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
@ApiResponse(responseCode = "401", description = "Требуется access JWT",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
@ApiResponse(responseCode = "403", description = "Недостаточно прав",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
@ApiResponse(responseCode = "503", description = "Сервис недоступен",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
class AdminOrderController(
    private val orderService: OrderService,
    private val mapper: CommerceDtoMapper,
    private val queryMapper: CommerceQueryMapper,
) {
    @GetMapping
    @Operation(operationId = "listAdminOrders", summary = "Получить список всех заказов маркетплейса (Admin)")
    @Parameter(name = "f[sellerId]", `in` = ParameterIn.QUERY, description = "UUID продавцов через запятую", schema = Schema(type = "string"))
    @Parameter(name = "f[buyerId]", `in` = ParameterIn.QUERY, description = "UUID покупателей через запятую", schema = Schema(type = "string"))
    @Parameter(name = "f[status]", `in` = ParameterIn.QUERY, description = "Статусы заказов через запятую", schema = Schema(type = "string"))
    @Parameter(name = "f[createdAt]", `in` = ParameterIn.QUERY, description = "Диапазон дат в формате <from>,<to> (ISO 8601)", schema = Schema(type = "string"))
    @Parameter(name = "sort", `in` = ParameterIn.QUERY,
        schema = Schema(type = "string", defaultValue = "createdAt,desc", allowableValues = ["createdAt,desc", "createdAt,asc", "totalAmount,desc", "totalAmount,asc"]))
    @Parameter(name = "page", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "0", defaultValue = "0"))
    @Parameter(name = "size", `in` = ParameterIn.QUERY,
        schema = Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20"))
    @ApiResponse(responseCode = "200", description = "Успешный ответ")
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun listAdminOrders(request: HttpServletRequest): OrderPageResponse {
        val query = queryMapper.adminOrderQuery(request)
        return mapper.toOrderPageResponse(orderService.listAdminOrders(query))
    }

    @GetMapping("/{id}")
    @Operation(operationId = "getAdminOrder", summary = "Получить детали любого заказа (Admin)")
    @ApiResponse(responseCode = "200", description = "Успешный ответ")
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "404", description = "Ресурс не найден",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun getAdminOrder(@PathVariable id: UUID): OrderResponse =
        mapper.toOrderResponse(orderService.getAdminOrder(id))

    @PatchMapping("/{id}/status", consumes = ["application/json"])
    @Operation(operationId = "updateAdminOrderStatus", summary = "Изменить статус любого заказа (Admin)")
    @ApiResponse(responseCode = "200", description = "Успешный ответ")
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "404", description = "Ресурс не найден",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "409", description = "Конфликт с текущим состоянием ресурса",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun updateAdminOrderStatus(
        @PathVariable id: UUID,
        @RequestBody body: UpdateOrderStatusRequest,
    ): OrderResponse {
        val target = body.status ?: throw InvalidCommerceQueryException("Field status is required")
        return mapper.toOrderResponse(orderService.updateAdminOrderStatus(id, mapper.toDomainStatus(target)))
    }
}
