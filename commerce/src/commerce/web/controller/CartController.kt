package commerce.web.controller

import commerce.domain.model.CommerceActor
import commerce.domain.service.CartService
import commerce.exception.FieldValidationException
import commerce.web.dto.AddCartItemRequest
import commerce.web.dto.CartResponse
import commerce.web.dto.UpdateCartItemRequest
import commerce.web.mapper.CommerceDtoMapper
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.util.UUID

@RestController
@RequestMapping("/api/v1/cart", produces = ["application/json"])
@Tag(name = "Cart", description = "US-4.1: Корзина покупателя (только ROLE_BUYER)")
@SecurityRequirement(name = "bearerAuth")
class CartController(
    private val cartService: CartService,
    private val mapper: CommerceDtoMapper,
) {
    @GetMapping
    @Operation(operationId = "getCart", summary = "Получить корзину покупателя")
    fun getCart(@AuthenticationPrincipal actor: CommerceActor): CartResponse =
        mapper.toCartResponse(cartService.getCart(actor.id))

    @PostMapping("/items", consumes = ["application/json"])
    @Operation(operationId = "addCartItem", summary = "Добавить товар в корзину")
    fun addCartItem(
        @AuthenticationPrincipal actor: CommerceActor,
        @RequestBody body: AddCartItemRequest,
    ): ResponseEntity<CartResponse> {
        val errors = LinkedHashMap<String, String>()
        if (body.productId == null) errors["productId"] = "Идентификатор товара обязателен"
        if (body.quantity == null) errors["quantity"] = "Количество обязательно"
        if (errors.isNotEmpty()) throw FieldValidationException(errors)

        val cart = cartService.addItem(actor.id, body.productId!!, body.quantity!!)
        return ResponseEntity.created(URI.create("/api/v1/cart")).body(mapper.toCartResponse(cart))
    }

    @PatchMapping("/items/{productId}", consumes = ["application/json"])
    @Operation(operationId = "updateCartItemQuantity", summary = "Изменить количество товара в корзине")
    fun updateCartItemQuantity(
        @AuthenticationPrincipal actor: CommerceActor,
        @PathVariable productId: UUID,
        @RequestBody body: UpdateCartItemRequest,
    ): CartResponse {
        val quantity = body.quantity ?: throw FieldValidationException(mapOf("quantity" to "Количество обязательно"))
        return mapper.toCartResponse(cartService.updateQuantity(actor.id, productId, quantity))
    }

    @DeleteMapping("/items/{productId}")
    @Operation(operationId = "removeCartItem", summary = "Удалить позицию из корзины")
    fun removeCartItem(
        @AuthenticationPrincipal actor: CommerceActor,
        @PathVariable productId: UUID,
    ): ResponseEntity<Void> {
        cartService.removeItem(actor.id, productId)
        return ResponseEntity.noContent().build()
    }

    @DeleteMapping
    @Operation(operationId = "clearCart", summary = "Полностью очистить корзину покупателя")
    fun clearCart(@AuthenticationPrincipal actor: CommerceActor): ResponseEntity<Void> {
        cartService.clearCart(actor.id)
        return ResponseEntity.noContent().build()
    }
}
