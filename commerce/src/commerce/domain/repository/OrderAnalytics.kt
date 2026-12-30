package commerce.domain.repository

import commerce.common.enums.OrderStatus
import commerce.domain.model.OrderModel

/** Best-effort analytics hook for order lifecycle events. Must never break transactions. */
interface OrderAnalytics {
    fun trackOrderCreated(order: OrderModel)
    fun trackOrderStatusChanged(order: OrderModel, previousStatus: OrderStatus)

    companion object {
        val NOOP: OrderAnalytics = object : OrderAnalytics {
            override fun trackOrderCreated(order: OrderModel) = Unit
            override fun trackOrderStatusChanged(order: OrderModel, previousStatus: OrderStatus) = Unit
        }
    }
}
