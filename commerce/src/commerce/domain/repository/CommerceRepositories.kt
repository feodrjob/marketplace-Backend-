package commerce.domain.repository

import commerce.common.enums.IdempotencyOperation
import commerce.domain.model.*
import java.time.Instant
import java.util.UUID

interface CartRepository {
    fun findByBuyerId(buyerId: UUID): List<CartItemModel>
    fun findItem(buyerId: UUID, productId: UUID): CartItemModel?
    fun addOrIncrement(buyerId: UUID, productId: UUID, quantityDelta: Int, now: Instant)
    fun updateQuantity(buyerId: UUID, productId: UUID, quantity: Int, now: Instant): Boolean
    fun deleteItem(buyerId: UUID, productId: UUID): Boolean
    fun clear(buyerId: UUID)
}

interface WalletRepository {
    fun findOrCreate(buyerId: UUID, now: Instant): WalletModel
    fun findOrCreateForUpdate(buyerId: UUID, now: Instant): WalletModel
    fun updateBalance(buyerId: UUID, newBalance: Long, newVersion: Long, now: Instant): WalletModel
}

interface BonusTransactionRepository {
    fun save(transaction: BonusTransactionModel): BonusTransactionModel
    fun findByBuyerId(buyerId: UUID, query: BonusTransactionQuery): BonusTransactionPage
}

interface OrderRepository {
    fun nextOrderNumber(now: Instant): String
    fun saveAll(orders: List<OrderModel>)
    fun findById(id: UUID): OrderModel?
    fun findByIdForUpdate(id: UUID): OrderModel?
    fun updateStatus(id: UUID, newStatus: commerce.common.enums.OrderStatus, now: Instant): OrderModel
    fun findBuyerOrders(buyerId: UUID, query: BuyerOrderQuery): OrderPage
    fun findSellerOrders(sellerId: UUID, query: SellerOrderQuery): OrderPage
    fun findAdminOrders(query: AdminOrderQuery): OrderPage
    fun getSellerStats(sellerId: UUID): SellerOrderStats
    fun existsByProductId(productId: UUID): Boolean
}

interface IdempotencyRepository {
    fun findTopUp(key: String, actorId: UUID, operation: IdempotencyOperation): IdempotencyLookup<WalletTopUpResult>?
    fun saveTopUp(key: String, actorId: UUID, operation: IdempotencyOperation, requestHash: String, result: WalletTopUpResult, now: Instant)
    fun findCheckout(key: String, actorId: UUID): IdempotencyLookup<CheckoutResult>?
    fun saveCheckout(key: String, actorId: UUID, requestHash: String, result: CheckoutResult, now: Instant)
}

interface CatalogProductLookup {
    fun validateBatch(productIds: Collection<UUID>): Map<UUID, CatalogProductSnapshot>
    fun reserveStock(items: List<StockChangeItem>)
    fun releaseStock(items: List<StockChangeItem>)
}

interface TransactionRunner {
    fun <T> inTransaction(block: () -> T): T
}
