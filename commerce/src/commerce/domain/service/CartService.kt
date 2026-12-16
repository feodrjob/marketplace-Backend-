package commerce.domain.service

import commerce.common.enums.CartProductStatus
import commerce.domain.model.CartItemView
import commerce.domain.model.CartView
import commerce.domain.model.CatalogProductSnapshot
import commerce.domain.repository.CartRepository
import commerce.domain.repository.CatalogProductLookup
import commerce.exception.FieldValidationException
import commerce.exception.ResourceNotFoundException
import java.time.Clock
import java.util.UUID

class CartService(
    private val cart: CartRepository,
    private val catalog: CatalogProductLookup,
    private val clock: Clock = Clock.systemUTC(),
) {
    fun getCart(buyerId: UUID): CartView {
        val items = cart.findByBuyerId(buyerId)
        if (items.isEmpty()) {
            return CartView(
                items = emptyList(),
                totalAmount = 0L,
                availableItemsCount = 0,
                unavailableItemsCount = 0,
                hasUnavailableItems = false,
            )
        }

        val snapshots = catalog.validateBatch(items.map { it.productId })
        val views = items.map { item ->
            val snapshot = snapshots[item.productId]
            if (snapshot == null) {
                CartItemView(
                    id = item.id,
                    productId = item.productId,
                    sellerId = null,
                    companyName = null,
                    title = null,
                    price = null,
                    imageMediaId = null,
                    quantity = item.quantity,
                    availableStock = null,
                    subtotal = null,
                    productStatus = CartProductStatus.DELETED,
                    available = false,
                    unavailableReason = "Товар удалён из каталога",
                    createdAt = item.createdAt,
                    updatedAt = item.updatedAt,
                )
            } else {
                val selfPurchase = snapshot.sellerId == buyerId
                val outOfStock = snapshot.stock <= 0
                val exceedsStock = item.quantity > snapshot.stock
                val available = snapshot.available && !selfPurchase && !outOfStock && !exceedsStock
                val reason = when {
                    selfPurchase -> "Нельзя купить собственный товар"
                    snapshot.status == CartProductStatus.ARCHIVED -> "Товар перенесён в архив"
                    snapshot.status == CartProductStatus.HIDDEN && snapshot.stock == 0 -> "Товар закончился"
                    snapshot.status == CartProductStatus.HIDDEN -> "Товар временно скрыт"
                    !snapshot.available -> "Категория товара недоступна"
                    outOfStock -> "Товар закончился"
                    exceedsStock -> "Доступно только ${snapshot.stock} шт."
                    else -> null
                }
                val subtotal = if (available) Math.multiplyExact(snapshot.price, item.quantity.toLong()) else null
                CartItemView(
                    id = item.id,
                    productId = item.productId,
                    sellerId = snapshot.sellerId,
                    companyName = snapshot.companyName,
                    title = snapshot.title,
                    price = snapshot.price,
                    imageMediaId = snapshot.imageMediaId,
                    quantity = item.quantity,
                    availableStock = snapshot.stock,
                    subtotal = subtotal,
                    productStatus = snapshot.status,
                    available = available,
                    unavailableReason = reason,
                    createdAt = item.createdAt,
                    updatedAt = item.updatedAt,
                )
            }
        }

        val availableCount = views.count { it.available }
        val unavailableCount = views.size - availableCount
        val totalAmount = views.filter { it.available }.sumOf { it.subtotal ?: 0L }
        return CartView(
            items = views,
            totalAmount = totalAmount,
            availableItemsCount = availableCount,
            unavailableItemsCount = unavailableCount,
            hasUnavailableItems = unavailableCount > 0,
        )
    }

    fun addItem(buyerId: UUID, productId: UUID, quantity: Int): CartView {
        if (quantity < 1) {
            throw FieldValidationException(mapOf("quantity" to "Количество должно быть не меньше 1"))
        }
        val snapshot = catalog.validateBatch(listOf(productId))[productId]
            ?: throw ResourceNotFoundException("Товар не найден")
        requireAvailableForCart(buyerId, snapshot)
        val existingQty = cart.findItem(buyerId, productId)?.quantity ?: 0
        val totalRequested = try {
            Math.addExact(existingQty, quantity)
        } catch (_: ArithmeticException) {
            throw FieldValidationException(mapOf("quantity" to "Доступно только ${snapshot.stock} шт."))
        }
        if (totalRequested > snapshot.stock) {
            val detail = if (existingQty > 0) {
                "Доступно только ${snapshot.stock} шт. (в корзине уже $existingQty)"
            } else {
                "Доступно только ${snapshot.stock} шт."
            }
            throw FieldValidationException(mapOf("quantity" to detail))
        }
        cart.addOrIncrement(buyerId, productId, quantity, clock.instant())
        return getCart(buyerId)
    }

    fun updateQuantity(buyerId: UUID, productId: UUID, quantity: Int): CartView {
        if (quantity < 0) {
            throw FieldValidationException(mapOf("quantity" to "Количество не может быть отрицательным"))
        }
        if (quantity == 0) {
            if (!cart.deleteItem(buyerId, productId)) {
                throw ResourceNotFoundException("Позиция в корзине не найдена")
            }
            return getCart(buyerId)
        }
        cart.findItem(buyerId, productId)
            ?: throw ResourceNotFoundException("Позиция в корзине не найдена")
        val snapshot = catalog.validateBatch(listOf(productId))[productId]
            ?: throw FieldValidationException(mapOf("productId" to "Товар удалён из каталога"))
        requireAvailableForCart(buyerId, snapshot)
        if (quantity > snapshot.stock) {
            throw FieldValidationException(mapOf("quantity" to "Доступно только ${snapshot.stock} шт."))
        }
        if (!cart.updateQuantity(buyerId, productId, quantity, clock.instant())) {
            throw ResourceNotFoundException("Позиция в корзине не найдена")
        }
        return getCart(buyerId)
    }

    fun removeItem(buyerId: UUID, productId: UUID) {
        if (!cart.deleteItem(buyerId, productId)) {
            throw ResourceNotFoundException("Позиция в корзине не найдена")
        }
    }

    fun clearCart(buyerId: UUID) {
        cart.clear(buyerId)
    }

    private fun requireAvailableForCart(buyerId: UUID, snapshot: CatalogProductSnapshot) {
        if (snapshot.sellerId == buyerId) {
            throw FieldValidationException(mapOf("productId" to "Нельзя добавить собственный товар в корзину"))
        }
        if (snapshot.stock <= 0) {
            throw FieldValidationException(mapOf("productId" to "Товара нет в наличии"))
        }
        if (!snapshot.available) {
            throw FieldValidationException(mapOf("productId" to "Товар недоступен для покупки"))
        }
    }
}
