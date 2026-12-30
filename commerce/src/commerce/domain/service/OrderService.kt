package commerce.domain.service

import commerce.common.enums.BonusOperationType
import commerce.common.enums.OrderStatus
import commerce.domain.model.AdminOrderQuery
import commerce.domain.model.BonusTransactionModel
import commerce.domain.model.BuyerOrderQuery
import commerce.domain.model.OrderModel
import commerce.domain.model.OrderPage
import commerce.domain.model.SellerOrderQuery
import commerce.domain.model.SellerOrderStats
import commerce.domain.model.StockChangeItem
import commerce.domain.repository.BonusTransactionRepository
import commerce.domain.repository.CatalogProductLookup
import commerce.domain.repository.OrderAnalytics
import commerce.domain.repository.OrderRepository
import commerce.domain.repository.TransactionRunner
import commerce.domain.repository.WalletRepository
import commerce.exception.BusinessConflictException
import commerce.exception.CommerceAccessDeniedException
import commerce.exception.ResourceNotFoundException
import java.time.Clock
import java.util.UUID

class OrderService(
    private val orders: OrderRepository,
    private val wallets: WalletRepository,
    private val transactions: BonusTransactionRepository,
    private val catalog: CatalogProductLookup,
    private val txRunner: TransactionRunner,
    private val clock: Clock = Clock.systemUTC(),
    private val analytics: OrderAnalytics = OrderAnalytics.NOOP,
) {
    fun listBuyerOrders(buyerId: UUID, query: BuyerOrderQuery): OrderPage =
        orders.findBuyerOrders(buyerId, query)

    fun getBuyerOrder(buyerId: UUID, orderId: UUID): OrderModel {
        val order = orders.findById(orderId) ?: throw ResourceNotFoundException("Заказ не найден")
        if (order.buyerId != buyerId) {
            throw CommerceAccessDeniedException("Доступ к чужому заказу запрещён")
        }
        return order
    }

    fun cancelOrder(buyerId: UUID, orderId: UUID): OrderModel {
        var previousStatus: OrderStatus? = null
        val updated = txRunner.inTransaction {
            val now = clock.instant()
            val order = orders.findByIdForUpdate(orderId) ?: throw ResourceNotFoundException("Заказ не найден")
            if (order.buyerId != buyerId) {
                throw CommerceAccessDeniedException("Доступ к чужому заказу запрещён")
            }
            if (order.status != OrderStatus.PAID && order.status != OrderStatus.IN_PROGRESS) {
                throw BusinessConflictException("Заказ в статусе ${order.status} нельзя отменить")
            }
            previousStatus = order.status

            val updatedOrder = orders.updateStatus(order.id, OrderStatus.CANCELLED, now)
            val wallet = wallets.findOrCreateForUpdate(buyerId, now)
            wallets.updateBalance(buyerId, Math.addExact(wallet.balance, order.totalAmount), wallet.version + 1, now)
            transactions.save(
                BonusTransactionModel(
                    id = UUID.randomUUID(),
                    buyerId = buyerId,
                    amount = order.totalAmount,
                    operationType = BonusOperationType.ORDER_REFUND,
                    orderId = order.id,
                    adminUserId = null,
                    reason = "Возврат за отменённый заказ ${order.orderNumber}",
                    idempotencyKey = null,
                    createdAt = now,
                ),
            )
            catalog.releaseStock(order.items.map { StockChangeItem(it.productId, it.quantity) })
            updatedOrder
        }
        previousStatus?.let { analytics.trackOrderStatusChanged(updated, it) }
        return updated
    }

    fun listSellerOrders(sellerId: UUID, query: SellerOrderQuery): OrderPage =
        orders.findSellerOrders(sellerId, query)

    fun getSellerOrder(sellerId: UUID, orderId: UUID): OrderModel {
        val order = orders.findById(orderId) ?: throw ResourceNotFoundException("Заказ не найден")
        if (order.sellerId != sellerId) {
            throw CommerceAccessDeniedException("Доступ к заказу другого продавца запрещён")
        }
        return order
    }

    fun getSellerStats(sellerId: UUID): SellerOrderStats = orders.getSellerStats(sellerId)

    fun updateSellerOrderStatus(sellerId: UUID, orderId: UUID, targetStatus: OrderStatus): OrderModel {
        var previousStatus: OrderStatus? = null
        val updated = txRunner.inTransaction {
            val now = clock.instant()
            val order = orders.findByIdForUpdate(orderId) ?: throw ResourceNotFoundException("Заказ не найден")
            if (order.sellerId != sellerId) {
                throw CommerceAccessDeniedException("Доступ к заказу другого продавца запрещён")
            }
            validateTransition(order.status, targetStatus)
            previousStatus = order.status
            orders.updateStatus(order.id, targetStatus, now)
        }
        previousStatus?.let { analytics.trackOrderStatusChanged(updated, it) }
        return updated
    }

    fun listAdminOrders(query: AdminOrderQuery): OrderPage = orders.findAdminOrders(query)

    fun getAdminOrder(orderId: UUID): OrderModel =
        orders.findById(orderId) ?: throw ResourceNotFoundException("Заказ не найден")

    fun updateAdminOrderStatus(orderId: UUID, targetStatus: OrderStatus): OrderModel {
        var previousStatus: OrderStatus? = null
        val updated = txRunner.inTransaction {
            val now = clock.instant()
            val order = orders.findByIdForUpdate(orderId) ?: throw ResourceNotFoundException("Заказ не найден")
            validateTransition(order.status, targetStatus)
            previousStatus = order.status
            orders.updateStatus(order.id, targetStatus, now)
        }
        previousStatus?.let { analytics.trackOrderStatusChanged(updated, it) }
        return updated
    }

    fun hasProductOrders(productId: UUID): Boolean = orders.existsByProductId(productId)

    private fun validateTransition(current: OrderStatus, target: OrderStatus) {
        val allowed = when (current) {
            OrderStatus.PAID -> target == OrderStatus.IN_PROGRESS
            OrderStatus.IN_PROGRESS -> target == OrderStatus.COMPLETED
            OrderStatus.COMPLETED, OrderStatus.CANCELLED -> false
        }
        if (!allowed) {
            throw BusinessConflictException("Недопустимый переход статуса заказа: $current → $target")
        }
    }
}
