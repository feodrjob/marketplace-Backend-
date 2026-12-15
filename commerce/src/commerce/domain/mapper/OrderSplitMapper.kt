package commerce.domain.mapper

import commerce.common.enums.OrderStatus
import commerce.domain.model.CartItemModel
import commerce.domain.model.CatalogProductSnapshot
import commerce.domain.model.OrderItemModel
import commerce.domain.model.OrderModel
import java.time.Instant
import java.util.UUID

/** Группирует позиции корзины по продавцам и формирует заказы со снимками. */
class OrderSplitMapper {
    fun splitToOrders(
        buyerId: UUID,
        items: List<Pair<CartItemModel, CatalogProductSnapshot>>,
        now: Instant,
        nextOrderNumber: () -> String,
    ): List<OrderModel> {
        val grouped = LinkedHashMap<UUID, MutableList<Pair<CartItemModel, CatalogProductSnapshot>>>()
        for (pair in items) {
            grouped.getOrPut(pair.second.sellerId) { mutableListOf() }.add(pair)
        }

        return grouped.entries.map { (sellerId, sellerItems) ->
            val orderItems = sellerItems.map { (cartItem, snapshot) ->
                val subtotal = Math.multiplyExact(snapshot.price, cartItem.quantity.toLong())
                OrderItemModel(
                    id = UUID.randomUUID(),
                    productId = snapshot.productId,
                    titleSnapshot = snapshot.title,
                    priceSnapshot = snapshot.price,
                    imageMediaIdSnapshot = snapshot.imageMediaId,
                    quantity = cartItem.quantity,
                    subtotal = subtotal,
                )
            }
            var totalAmount = 0L
            for (orderItem in orderItems) {
                totalAmount = Math.addExact(totalAmount, orderItem.subtotal)
            }
            OrderModel(
                id = UUID.randomUUID(),
                orderNumber = nextOrderNumber(),
                buyerId = buyerId,
                sellerId = sellerId,
                sellerNameSnapshot = sellerItems.first().second.companyName,
                totalAmount = totalAmount,
                status = OrderStatus.PAID,
                items = orderItems,
                createdAt = now,
                updatedAt = now,
            )
        }
    }
}
