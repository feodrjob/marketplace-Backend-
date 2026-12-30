package commerce.domain.service

import commerce.common.enums.BonusOperationType
import commerce.domain.mapper.OrderSplitMapper
import commerce.domain.model.BonusTransactionModel
import commerce.domain.model.CheckoutResult
import commerce.domain.model.OrderPaymentRef
import commerce.domain.model.StockChangeItem
import commerce.domain.repository.BonusTransactionRepository
import commerce.domain.repository.CartRepository
import commerce.domain.repository.CatalogProductLookup
import commerce.domain.repository.IdempotencyRepository
import commerce.domain.repository.OrderAnalytics
import commerce.domain.repository.OrderRepository
import commerce.domain.repository.TransactionRunner
import commerce.domain.repository.WalletRepository
import commerce.exception.BusinessConflictException
import commerce.exception.ValidationBusinessException
import java.time.Clock
import java.util.UUID

class CheckoutService(
    private val cart: CartRepository,
    private val wallets: WalletRepository,
    private val transactions: BonusTransactionRepository,
    private val orders: OrderRepository,
    private val idempotency: IdempotencyRepository,
    private val catalog: CatalogProductLookup,
    private val txRunner: TransactionRunner,
    private val splitter: OrderSplitMapper = OrderSplitMapper(),
    private val clock: Clock = Clock.systemUTC(),
    private val analytics: OrderAnalytics = OrderAnalytics.NOOP,
) {
    fun checkout(
        buyerId: UUID,
        idempotencyKey: String,
        expectedTotalAmount: Long?,
    ): CheckoutResult {
        if (expectedTotalAmount != null && expectedTotalAmount < 1L) {
            throw ValidationBusinessException("Ожидаемая сумма должна быть положительной")
        }
        val requestHash = WalletService.sha256("CHECKOUT:$buyerId:${expectedTotalAmount ?: "none"}")

        var createdFreshly = false
        val result = txRunner.inTransaction {
            val now = clock.instant()
            val wallet = wallets.findOrCreateForUpdate(buyerId, now)

            val existing = idempotency.findCheckout(idempotencyKey, buyerId)
            if (existing != null) {
                if (existing.requestHash != requestHash) {
                    throw BusinessConflictException("Idempotency-Key уже использован с другими параметрами")
                }
                return@inTransaction existing.result
            }

            val cartItems = cart.findByBuyerId(buyerId)
            if (cartItems.isEmpty()) {
                throw ValidationBusinessException("Корзина пуста")
            }

            val snapshots = catalog.validateBatch(cartItems.map { it.productId })
            val resolved = cartItems.map { item ->
                val snapshot = snapshots[item.productId]
                    ?: throw BusinessConflictException("Некоторые товары из корзины удалены из каталога")
                if (snapshot.sellerId == buyerId) {
                    throw ValidationBusinessException("Нельзя оформить заказ на собственный товар")
                }
                if (!snapshot.available || snapshot.stock <= 0) {
                    throw BusinessConflictException("Товар '${snapshot.title}' недоступен для покупки")
                }
                if (item.quantity > snapshot.stock) {
                    throw BusinessConflictException("Недостаточно товара '${snapshot.title}' на складе: доступно ${snapshot.stock}, запрошено ${item.quantity}")
                }
                item to snapshot
            }

            val createdOrders = splitter.splitToOrders(buyerId, resolved, now) {
                orders.nextOrderNumber(now)
            }
            var totalPaid = 0L
            for (order in createdOrders) {
                totalPaid = Math.addExact(totalPaid, order.totalAmount)
            }

            if (expectedTotalAmount != null && expectedTotalAmount != totalPaid) {
                throw BusinessConflictException("Актуальная стоимость корзины изменилась перед оплатой")
            }
            if (wallet.balance < totalPaid) {
                throw ValidationBusinessException("Недостаточно бонусов на счёте")
            }

            val stockItems = resolved.map { (item, _) -> StockChangeItem(item.productId, item.quantity) }
            catalog.reserveStock(stockItems)

            try {
                orders.saveAll(createdOrders)
                val remainingBalance = wallet.balance - totalPaid
                wallets.updateBalance(buyerId, remainingBalance, wallet.version + 1, now)

                val paymentRefs = createdOrders.map { order ->
                    val tx = transactions.save(
                        BonusTransactionModel(
                            id = UUID.randomUUID(),
                            buyerId = buyerId,
                            amount = -order.totalAmount,
                            operationType = BonusOperationType.ORDER_PAYMENT,
                            orderId = order.id,
                            adminUserId = null,
                            reason = "Оплата заказа ${order.orderNumber}",
                            idempotencyKey = idempotencyKey,
                            createdAt = now,
                        ),
                    )
                    OrderPaymentRef(orderId = order.id, transactionId = tx.id)
                }

                cart.clear(buyerId)
                val result = CheckoutResult(
                    orders = createdOrders,
                    totalPaid = totalPaid,
                    remainingBalance = remainingBalance,
                    transactions = paymentRefs,
                )
                idempotency.saveCheckout(idempotencyKey, buyerId, requestHash, result, now)
                createdFreshly = true
                result
            } catch (ex: Throwable) {
                try {
                    catalog.releaseStock(stockItems)
                } catch (_: Throwable) {
                    // Best-effort compensating release if DB commit fails after reserving stock.
                }
                throw ex
            }
        }
        if (createdFreshly) {
            result.orders.forEach { analytics.trackOrderCreated(it) }
        }
        return result
    }
}
