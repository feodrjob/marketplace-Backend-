package catalog.domain.support

import catalog.domain.repository.OrderHistoryLookup
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Память для признака «товар уже был в заказах».
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see OrderHistoryLookup
 */
class InMemoryOrderHistoryLookup : OrderHistoryLookup {
    private val ordered = ConcurrentHashMap.newKeySet<UUID>()

    fun markOrdered(productId: UUID) {
        ordered.add(productId)
    }

    override fun hasOrders(productId: UUID): Boolean = productId in ordered
}
