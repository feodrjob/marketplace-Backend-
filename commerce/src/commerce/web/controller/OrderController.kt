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
import commerce.web.dto.error.ProblemResponse
import commerce.web.dto.error.ValidationProblemResponse
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.enums.ParameterIn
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
@ApiResponse(responseCode = "401", description = "Требуется access JWT",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
@ApiResponse(responseCode = "403", description = "Недостаточно прав",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
@ApiResponse(responseCode = "503", description = "Сервис недоступен",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
class OrderController(
    private val checkoutService: CheckoutService,
    private val orderService: OrderService,
    private val mapper: CommerceDtoMapper,
    private val queryMapper: CommerceQueryMapper,
) {
    @PostMapping("/checkout")
    @Operation(operationId = "checkoutOrders", summary = "Оформить заказ из корзины")
    @ApiResponse(responseCode = "201", description = "Заказы созданы",
        content = [Content(mediaType = "application/json", schema = Schema(implementation = CheckoutResponse::class))])
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "409", description = "Конфликт с текущим состоянием ресурса",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "422", description = "Ошибки валидации полей",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ValidationProblemResponse::class))])
    fun checkoutOrders(
        @AuthenticationPrincipal actor: CommerceActor,
        @Parameter(required = true, schema = Schema(type = "string", format = "uuid"))
        @RequestHeader("Idempotency-Key", required = false) rawKey: String?,
        @RequestBody(required = false) body: CheckoutRequest?,
    ): ResponseEntity<CheckoutResponse> {
        val key = queryMapper.requireIdempotencyKey(rawKey)
        val result = checkoutService.checkout(actor.id, key, body?.expectedTotalAmount)
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toCheckoutResponse(result))
    }

    @GetMapping
    @Operation(operationId = "listBuyerOrders", summary = "Получить историю своих заказов")
    @Parameter(name = "q", `in` = ParameterIn.QUERY, description = "Поиск по номеру заказа или названию товара", schema = Schema(type = "string"))
    @Parameter(name = "f[status]", `in` = ParameterIn.QUERY, description = "Статусы заказов через запятую", schema = Schema(type = "string"))
    @Parameter(name = "sort", `in` = ParameterIn.QUERY,
        schema = Schema(type = "string", defaultValue = "createdAt,desc", allowableValues = ["createdAt,desc", "createdAt,asc", "totalAmount,desc", "totalAmount,asc"]))
    @Parameter(name = "page", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", minimum = "0", defaultValue = "0"))
    @Parameter(name = "size", `in` = ParameterIn.QUERY,
        schema = Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20"))
    @ApiResponse(responseCode = "200", description = "Успешный ответ")
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun listBuyerOrders(
        @AuthenticationPrincipal actor: CommerceActor,
        request: HttpServletRequest,
    ): OrderPageResponse {
        val query = queryMapper.buyerOrderQuery(request)
        return mapper.toOrderPageResponse(orderService.listBuyerOrders(actor.id, query))
    }

    @GetMapping("/{id}")
    @Operation(operationId = "getBuyerOrder", summary = "Получить детали своего заказа")
    @ApiResponse(responseCode = "200", description = "Успешный ответ")
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "404", description = "Ресурс не найден",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun getBuyerOrder(
        @AuthenticationPrincipal actor: CommerceActor,
        @PathVariable id: UUID,
    ): OrderResponse = mapper.toOrderResponse(orderService.getBuyerOrder(actor.id, id))

    @PostMapping("/{id}/cancel")
    @Operation(operationId = "cancelBuyerOrder", summary = "Отменить свой заказ и вернуть бонусы")
    @ApiResponse(responseCode = "200", description = "Успешный ответ")
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "404", description = "Ресурс не найден",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "409", description = "Конфликт с текущим состоянием ресурса",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun cancelBuyerOrder(
        @AuthenticationPrincipal actor: CommerceActor,
        @PathVariable id: UUID,
    ): OrderResponse = mapper.toOrderResponse(orderService.cancelOrder(actor.id, id))
}
