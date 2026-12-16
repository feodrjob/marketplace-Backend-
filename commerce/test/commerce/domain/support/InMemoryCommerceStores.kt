package commerce.domain.support

import commerce.common.enums.IdempotencyOperation
import commerce.common.enums.OrderStatus
import commerce.domain.model.AdminOrderQuery
import commerce.domain.model.BonusTransactionModel
import commerce.domain.model.BonusTransactionPage
import commerce.domain.model.BonusTransactionQuery
import commerce.domain.model.BuyerOrderQuery
import commerce.domain.model.CartItemModel
import commerce.domain.model.CatalogProductSnapshot
import commerce.domain.model.CheckoutResult
import commerce.domain.model.IdempotencyLookup
import commerce.domain.model.OrderModel
import commerce.domain.model.OrderPage
import commerce.domain.model.OrderSort
import commerce.domain.model.SellerOrderQuery
import commerce.domain.model.SellerOrderStats
import commerce.domain.model.WalletModel
import commerce.domain.model.WalletTopUpResult
import commerce.domain.repository.BonusTransactionRepository
import commerce.domain.repository.CartRepository
import commerce.domain.repository.CatalogProductLookup
import commerce.domain.repository.IdempotencyRepository
import commerce.domain.repository.OrderRepository
import commerce.domain.repository.TransactionRunner
import commerce.domain.repository.WalletRepository
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class DirectTransactionRunner : TransactionRunner {
    override fun <T> inTransaction(block: () -> T): T = block()
}

class InMemoryCartRepository : CartRepository {
    private val items = mutableListOf<CartItemModel>()

    override fun findByBuyerId(buyerId: UUID): List<CartItemModel> =
        items.filter { it.buyerId == buyerId }.sortedWith(compareBy({ it.createdAt }, { it.id }))

    override fun findItem(buyerId: UUID, productId: UUID): CartItemModel? =
        items.firstOrNull { it.buyerId == buyerId && it.productId == productId }

    override fun addOrIncrement(buyerId: UUID, productId: UUID, quantityDelta: Int, now: Instant) {
        val index = items.indexOfFirst { it.buyerId == buyerId && it.productId == productId }
        if (index >= 0) {
            val current = items[index]
            items[index] = current.copy(quantity = current.quantity + quantityDelta, updatedAt = now)
        } else {
            items.add(CartItemModel(UUID.randomUUID(), buyerId, productId, quantityDelta, now, now))
        }
    }

    override fun updateQuantity(buyerId: UUID, productId: UUID, quantity: Int, now: Instant): Boolean {
        val index = items.indexOfFirst { it.buyerId == buyerId && it.productId == productId }
        if (index < 0) return false
        items[index] = items[index].copy(quantity = quantity, updatedAt = now)
        return true
    }

    override fun deleteItem(buyerId: UUID, productId: UUID): Boolean =
        items.removeIf { it.buyerId == buyerId && it.productId == productId }

    override fun clear(buyerId: UUID) {
        items.removeIf { it.buyerId == buyerId }
    }
}

class InMemoryWalletRepository : WalletRepository {
    private val wallets = ConcurrentHashMap<UUID, WalletModel>()

    override fun findOrCreate(buyerId: UUID, now: Instant): WalletModel =
        wallets.computeIfAbsent(buyerId) { WalletModel(buyerId, 0L, 0L, now) }

    override fun findOrCreateForUpdate(buyerId: UUID, now: Instant): WalletModel =
        findOrCreate(buyerId, now)

    override fun updateBalance(buyerId: UUID, newBalance: Long, newVersion: Long, now: Instant): WalletModel {
        val updated = WalletModel(buyerId, newBalance, newVersion, now)
        wallets[buyerId] = updated
        return updated
    }
}

class InMemoryBonusTransactionRepository : BonusTransactionRepository {
    val all = mutableListOf<BonusTransactionModel>()

    override fun save(transaction: BonusTransactionModel): BonusTransactionModel {
        all.add(transaction)
        return transaction
    }

    override fun findByBuyerId(buyerId: UUID, query: BonusTransactionQuery): BonusTransactionPage {
        val filtered = all.filter {
            it.buyerId == buyerId &&
                (query.operationTypes.isEmpty() || it.operationType in query.operationTypes)
        }.sortedWith(compareByDescending<BonusTransactionModel> { it.createdAt }.thenBy { it.id })
        val offset = query.page * query.size
        val pageItems = if (offset >= filtered.size) emptyList() else filtered.drop(offset).take(query.size)
        return BonusTransactionPage(pageItems, query.page, query.size, filtered.size.toLong())
    }
}

class InMemoryOrderRepository : OrderRepository {
    private val seq = AtomicLong(0)
    private val orders = linkedMapOf<UUID, OrderModel>()

    override fun nextOrderNumber(now: Instant): String =
        "ORD-20261216-${seq.incrementAndGet().toString().padStart(6, '0')}"

    override fun saveAll(orders: List<OrderModel>) {
        orders.forEach { this.orders[it.id] = it }
    }

    override fun findById(id: UUID): OrderModel? = orders[id]

    override fun findByIdForUpdate(id: UUID): OrderModel? = orders[id]

    override fun updateStatus(id: UUID, newStatus: OrderStatus, now: Instant): OrderModel {
        val current = orders.getValue(id)
        val updated = current.copy(status = newStatus, updatedAt = now)
        orders[id] = updated
        return updated
    }

    override fun findBuyerOrders(buyerId: UUID, query: BuyerOrderQuery): OrderPage {
        val q = query.q?.trim().orEmpty().lowercase()
        val filtered = orders.values.filter { order ->
            order.buyerId == buyerId &&
                (query.statuses.isEmpty() || order.status in query.statuses) &&
                (q.isEmpty() || order.orderNumber.lowercase().contains(q) || order.items.any { it.titleSnapshot.lowercase().contains(q) })
        }
        return paginate(filtered, query.sort, query.page, query.size)
    }

    override fun findSellerOrders(sellerId: UUID, query: SellerOrderQuery): OrderPage {
        val filtered = orders.values.filter { order ->
            order.sellerId == sellerId && (query.statuses.isEmpty() || order.status in query.statuses)
        }
        return paginate(filtered, query.sort, query.page, query.size)
    }

    override fun findAdminOrders(query: AdminOrderQuery): OrderPage {
        val filtered = orders.values.filter { order ->
            (query.sellerIds.isEmpty() || order.sellerId in query.sellerIds) &&
                (query.buyerIds.isEmpty() || order.buyerId in query.buyerIds) &&
                (query.statuses.isEmpty() || order.status in query.statuses) &&
                (query.createdFrom == null || !order.createdAt.isBefore(query.createdFrom)) &&
                (query.createdTo == null || !order.createdAt.isAfter(query.createdTo))
        }
        return paginate(filtered, query.sort, query.page, query.size)
    }

    override fun getSellerStats(sellerId: UUID): SellerOrderStats {
        val sellerOrders = orders.values.filter { it.sellerId == sellerId }
        return SellerOrderStats(
            completedOrders = sellerOrders.count { it.status == OrderStatus.COMPLETED }.toLong(),
            earnedAmount = sellerOrders.filter { it.status == OrderStatus.COMPLETED }.sumOf { it.totalAmount },
            activeOrders = sellerOrders.count { it.status == OrderStatus.PAID || it.status == OrderStatus.IN_PROGRESS }.toLong(),
        )
    }

    override fun existsByProductId(productId: UUID): Boolean =
        orders.values.any { o -> o.items.any { it.productId == productId } }

    private fun paginate(list: List<OrderModel>, sort: OrderSort, page: Int, size: Int): OrderPage {
        val comparator = when (sort) {
            OrderSort.CREATED_AT_DESC -> compareByDescending<OrderModel> { it.createdAt }.thenBy { it.id }
            OrderSort.CREATED_AT_ASC -> compareBy<OrderModel> { it.createdAt }.thenBy { it.id }
            OrderSort.TOTAL_AMOUNT_DESC -> compareByDescending<OrderModel> { it.totalAmount }.thenBy { it.id }
            OrderSort.TOTAL_AMOUNT_ASC -> compareBy<OrderModel> { it.totalAmount }.thenBy { it.id }
        }
        val sorted = list.sortedWith(comparator)
        val offset = page * size
        val pageItems = if (offset >= sorted.size) emptyList() else sorted.drop(offset).take(size)
        return OrderPage(pageItems, page, size, sorted.size.toLong())
    }
}

class InMemoryIdempotencyRepository : IdempotencyRepository {
    private data class Key(val key: String, val actorId: UUID, val operation: IdempotencyOperation)

    private val topUps = ConcurrentHashMap<Key, IdempotencyLookup<WalletTopUpResult>>()
    private val checkouts = ConcurrentHashMap<Key, IdempotencyLookup<CheckoutResult>>()

    override fun findTopUp(key: String, actorId: UUID, operation: IdempotencyOperation): IdempotencyLookup<WalletTopUpResult>? =
        topUps[Key(key, actorId, operation)]

    override fun saveTopUp(
        key: String,
        actorId: UUID,
        operation: IdempotencyOperation,
        requestHash: String,
        result: WalletTopUpResult,
        now: Instant,
    ) {
        topUps[Key(key, actorId, operation)] = IdempotencyLookup(requestHash, result)
    }

    override fun findCheckout(key: String, actorId: UUID): IdempotencyLookup<CheckoutResult>? =
        checkouts[Key(key, actorId, IdempotencyOperation.CHECKOUT)]

    override fun saveCheckout(
        key: String,
        actorId: UUID,
        requestHash: String,
        result: CheckoutResult,
        now: Instant,
    ) {
        checkouts[Key(key, actorId, IdempotencyOperation.CHECKOUT)] = IdempotencyLookup(requestHash, result)
    }
}

class InMemoryCatalogProductLookup : CatalogProductLookup {
    val products = ConcurrentHashMap<UUID, CatalogProductSnapshot>()

    fun put(snapshot: CatalogProductSnapshot) {
        products[snapshot.productId] = snapshot
    }

    fun remove(productId: UUID) {
        products.remove(productId)
    }

    override fun validateBatch(productIds: Collection<UUID>): Map<UUID, CatalogProductSnapshot> =
        productIds.mapNotNull { id -> products[id]?.let { id to it } }.toMap()

    @Synchronized
    override fun reserveStock(items: List<commerce.domain.model.StockChangeItem>) {
        for (item in items) {
            val current = products[item.productId]
                ?: throw commerce.exception.BusinessConflictException("Товар не найден")
            if (!current.available || current.stock < item.quantity) {
                throw commerce.exception.BusinessConflictException(
                    "Недостаточно товара '${current.title}' на складе: доступно ${current.stock}, запрошено ${item.quantity}",
                )
            }
        }
        for (item in items) {
            val current = products.getValue(item.productId)
            val remaining = current.stock - item.quantity
            val nextStatus = if (remaining == 0) commerce.common.enums.CartProductStatus.HIDDEN else current.status
            products[item.productId] = current.copy(
                stock = remaining,
                status = nextStatus,
                available = remaining > 0 && nextStatus == commerce.common.enums.CartProductStatus.ACTIVE,
            )
        }
    }

    @Synchronized
    override fun releaseStock(items: List<commerce.domain.model.StockChangeItem>) {
        for (item in items) {
            val current = products[item.productId] ?: continue
            val newStock = current.stock + item.quantity
            val nextStatus = if (current.status == commerce.common.enums.CartProductStatus.HIDDEN && current.stock == 0 && newStock > 0) {
                commerce.common.enums.CartProductStatus.ACTIVE
            } else {
                current.status
            }
            products[item.productId] = current.copy(
                stock = newStock,
                status = nextStatus,
                available = newStock > 0 && nextStatus == commerce.common.enums.CartProductStatus.ACTIVE,
            )
        }
    }
}
