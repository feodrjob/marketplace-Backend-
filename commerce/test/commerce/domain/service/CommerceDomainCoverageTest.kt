package commerce.domain.service

import commerce.common.enums.BonusOperationType
import commerce.common.enums.CartProductStatus
import commerce.common.enums.IdempotencyOperation
import commerce.common.enums.OrderStatus
import commerce.common.enums.TopUpMethod
import commerce.domain.model.BonusTransactionModel
import commerce.domain.model.BonusTransactionPage
import commerce.domain.model.BonusTransactionQuery
import commerce.domain.model.CartItemModel
import commerce.domain.model.CatalogProductSnapshot
import commerce.domain.model.CheckoutResult
import commerce.domain.model.IdempotencyLookup
import commerce.domain.model.OrderItemModel
import commerce.domain.model.OrderModel
import commerce.domain.model.StockChangeItem
import commerce.domain.model.WalletModel
import commerce.domain.model.WalletTopUpResult
import commerce.domain.repository.BonusTransactionRepository
import commerce.domain.repository.CartRepository
import commerce.domain.repository.CatalogProductLookup
import commerce.domain.repository.IdempotencyRepository
import commerce.domain.repository.OrderRepository
import commerce.domain.repository.TransactionRunner
import commerce.domain.repository.WalletRepository
import commerce.exception.BusinessConflictException
import commerce.exception.CommerceAccessDeniedException
import commerce.exception.FieldValidationException
import commerce.exception.ResourceNotFoundException
import commerce.exception.ValidationBusinessException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class CommerceDomainCoverageTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC)
    private val buyer = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val seller = UUID.fromString("00000000-0000-0000-0000-000000000002")
    private val other = UUID.fromString("00000000-0000-0000-0000-000000000003")
    private val product = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val missing = UUID.fromString("00000000-0000-0000-0000-000000000011")

    @Test
    @DisplayName("Корзина собирает причины недоступности и проверяет остаток")
    fun cartReasonsAndQuantityRules() {
        val cart = MemoryCart()
        val catalog = MemoryCatalog()
        val service = CartService(cart, catalog, clock)
        assertEquals(0, service.getCart(buyer).items.size)

        catalog.put(snapshot(product, seller, stock = Int.MAX_VALUE, status = CartProductStatus.ACTIVE, available = true))
        cart.addOrIncrement(buyer, product, 1, clock.instant())
        assertThrows(FieldValidationException::class.java) { service.addItem(buyer, product, Int.MAX_VALUE) }
        cart.clear(buyer)
        catalog.put(snapshot(product, seller, stock = 3, status = CartProductStatus.ACTIVE, available = true))
        service.addItem(buyer, product, 1)
        assertEquals(1, service.getCart(buyer).availableItemsCount)
        service.addItem(buyer, product, 1)
        assertEquals(2, cart.findItem(buyer, product)!!.quantity)

        assertThrows(FieldValidationException::class.java) { service.addItem(buyer, product, 0) }
        assertThrows(ResourceNotFoundException::class.java) { service.addItem(buyer, missing, 1) }
        assertThrows(FieldValidationException::class.java) { service.addItem(buyer, product, 5) }
        assertThrows(FieldValidationException::class.java) { service.updateQuantity(buyer, product, -1) }
        assertThrows(ResourceNotFoundException::class.java) { service.updateQuantity(buyer, missing, 1) }
        assertThrows(FieldValidationException::class.java) { service.updateQuantity(buyer, product, 9) }
        service.updateQuantity(buyer, product, 3)
        assertEquals(3, cart.findItem(buyer, product)!!.quantity)
        cart.rejectUpdate = true
        assertThrows(ResourceNotFoundException::class.java) { service.updateQuantity(buyer, product, 2) }
        cart.rejectUpdate = false
        service.updateQuantity(buyer, product, 0)
        assertThrows(ResourceNotFoundException::class.java) { service.updateQuantity(buyer, product, 0) }
        assertThrows(ResourceNotFoundException::class.java) { service.removeItem(buyer, product) }

        catalog.put(snapshot(product, buyer, stock = 2))
        assertThrows(FieldValidationException::class.java) { service.addItem(buyer, product, 1) }
        catalog.put(snapshot(product, seller, stock = 0))
        assertThrows(FieldValidationException::class.java) { service.addItem(buyer, product, 1) }
        catalog.put(snapshot(product, seller, stock = 2, available = false))
        assertThrows(FieldValidationException::class.java) { service.addItem(buyer, product, 1) }

        cart.addOrIncrement(buyer, product, 1, clock.instant())
        catalog.put(snapshot(product, buyer, stock = 5))
        assertEquals("Нельзя купить собственный товар", service.getCart(buyer).items.single().unavailableReason)
        catalog.put(snapshot(product, seller, stock = 5, status = CartProductStatus.ARCHIVED, available = false))
        assertEquals("Товар перенесён в архив", service.getCart(buyer).items.single().unavailableReason)
        catalog.put(snapshot(product, seller, stock = 0, status = CartProductStatus.HIDDEN, available = false))
        assertEquals("Товар закончился", service.getCart(buyer).items.single().unavailableReason)
        catalog.put(snapshot(product, seller, stock = 2, status = CartProductStatus.HIDDEN, available = false))
        assertEquals("Товар временно скрыт", service.getCart(buyer).items.single().unavailableReason)
        catalog.put(snapshot(product, seller, stock = 2, available = false))
        assertEquals("Категория товара недоступна", service.getCart(buyer).items.single().unavailableReason)
        catalog.put(snapshot(product, seller, stock = 0, available = true))
        assertEquals("Товар закончился", service.getCart(buyer).items.single().unavailableReason)
        catalog.put(snapshot(product, seller, stock = 0, available = true))
        cart.clear(buyer)
        cart.addOrIncrement(buyer, product, 2, clock.instant())
        catalog.put(snapshot(product, seller, stock = 1, available = true))
        assertTrue(service.getCart(buyer).items.single().unavailableReason!!.startsWith("Доступно только"))
        catalog.remove(product)
        assertEquals("Товар удалён из каталога", service.getCart(buyer).items.single().unavailableReason)
        assertThrows(FieldValidationException::class.java) { service.updateQuantity(buyer, product, 1) }
        service.clearCart(buyer)
        assertTrue(service.getCart(buyer).items.isEmpty())
    }

    @Test
    @DisplayName("Чекаут отвергает пустую корзину, чужой товар и нехватку бонусов")
    fun checkoutRejectsInvalidCartAndReleasesOnFailure() {
        val cart = MemoryCart()
        val wallets = MemoryWallets()
        val txs = MemoryTx()
        val orders = MemoryOrders()
        val idem = MemoryIdem()
        val catalog = MemoryCatalog()
        val checkout = CheckoutService(cart, wallets, txs, orders, idem, catalog, DirectTx(), clock = clock)
        wallets.findOrCreate(buyer, clock.instant())

        assertThrows(ValidationBusinessException::class.java) { checkout.checkout(buyer, "k", 0) }
        assertThrows(ValidationBusinessException::class.java) { checkout.checkout(buyer, "k", null) }

        catalog.put(snapshot(product, seller, stock = 2, price = 10))
        cart.addOrIncrement(buyer, product, 1, clock.instant())
        catalog.remove(product)
        assertThrows(BusinessConflictException::class.java) { checkout.checkout(buyer, "k1", null) }
        catalog.put(snapshot(product, buyer, stock = 2, price = 10))
        assertThrows(ValidationBusinessException::class.java) { checkout.checkout(buyer, "k2", null) }
        catalog.put(snapshot(product, seller, stock = 0, available = false, price = 10))
        assertThrows(BusinessConflictException::class.java) { checkout.checkout(buyer, "k3", null) }
        catalog.put(snapshot(product, seller, stock = 1, price = 10))
        cart.clear(buyer)
        cart.addOrIncrement(buyer, product, 2, clock.instant())
        assertThrows(BusinessConflictException::class.java) { checkout.checkout(buyer, "k4", null) }
        cart.clear(buyer)
        cart.addOrIncrement(buyer, product, 1, clock.instant())
        catalog.put(snapshot(product, seller, stock = 2, price = 10))
        assertThrows(BusinessConflictException::class.java) { checkout.checkout(buyer, "k5", 99) }
        assertThrows(ValidationBusinessException::class.java) { checkout.checkout(buyer, "k6", null) }

        wallets.updateBalance(buyer, 100, 1, clock.instant())
        val paid = checkout.checkout(buyer, "same", 10)
        assertEquals(10, paid.totalPaid)
        assertEquals(paid.totalPaid, checkout.checkout(buyer, "same", 10).totalPaid)
        assertThrows(BusinessConflictException::class.java) { checkout.checkout(buyer, "same", 11) }

        cart.addOrIncrement(buyer, product, 1, clock.instant())
        orders.failSave = true
        catalog.releaseFails = true
        assertThrows(IllegalStateException::class.java) { checkout.checkout(buyer, "boom", null) }
        assertTrue(catalog.released)
    }

    @Test
    @DisplayName("Кошелёк и заказы закрывают отказные ветки")
    fun walletAndOrderGuards() {
        val wallets = MemoryWallets()
        val txs = MemoryTx()
        val idem = MemoryIdem()
        val orders = MemoryOrders()
        val catalog = MemoryCatalog()
        val wallet = WalletService(wallets, txs, idem, DirectTx(), clock)
        val orderService = OrderService(orders, wallets, txs, catalog, DirectTx(), clock)

        assertEquals(0, wallet.openWallet(buyer).balance)
        assertEquals(0, wallet.getWallet(buyer).balance)
        assertThrows(FieldValidationException::class.java) { wallet.selfTopUp(buyer, "a", 0, TopUpMethod.FAKE_SBP) }
        assertThrows(FieldValidationException::class.java) { wallet.selfTopUp(buyer, "a", 10, null) }
        val topped = wallet.selfTopUp(buyer, "top", 20, TopUpMethod.FAKE_SBP)
        assertEquals(20, topped.wallet.balance)
        assertEquals(20, wallet.selfTopUp(buyer, "top", 20, TopUpMethod.FAKE_SBP).wallet.balance)
        assertThrows(BusinessConflictException::class.java) { wallet.selfTopUp(buyer, "top", 21, TopUpMethod.FAKE_SBP) }
        assertThrows(CommerceAccessDeniedException::class.java) { wallet.adminTopUp(buyer, buyer, "adm", 5, "gift") }
        assertThrows(FieldValidationException::class.java) { wallet.adminTopUp(other, buyer, "adm", 0, " ") }
        val admin = wallet.adminTopUp(other, buyer, "adm", 5, " gift ")
        assertEquals(25, admin.wallet.balance)
        assertEquals(25, wallet.adminTopUp(other, buyer, "adm", 5, "gift").wallet.balance)
        assertThrows(BusinessConflictException::class.java) { wallet.adminTopUp(other, buyer, "adm", 6, "gift") }
        assertEquals(2, wallet.listTransactions(buyer, BonusTransactionQuery()).total)

        val paid = sampleOrder(OrderStatus.PAID)
        orders.saveAll(listOf(paid))
        assertEquals(paid.id, orderService.getBuyerOrder(buyer, paid.id).id)
        assertThrows(ResourceNotFoundException::class.java) { orderService.getBuyerOrder(buyer, UUID.randomUUID()) }
        assertThrows(CommerceAccessDeniedException::class.java) { orderService.getBuyerOrder(other, paid.id) }
        assertThrows(CommerceAccessDeniedException::class.java) { orderService.cancelOrder(other, paid.id) }
        assertEquals(OrderStatus.CANCELLED, orderService.cancelOrder(buyer, paid.id).status)
        assertThrows(BusinessConflictException::class.java) { orderService.cancelOrder(buyer, paid.id) }

        val progress = sampleOrder(OrderStatus.IN_PROGRESS)
        orders.saveAll(listOf(progress))
        assertEquals(OrderStatus.CANCELLED, orderService.cancelOrder(buyer, progress.id).status)
        val done = sampleOrder(OrderStatus.COMPLETED)
        orders.saveAll(listOf(done))
        assertThrows(BusinessConflictException::class.java) { orderService.cancelOrder(buyer, done.id) }

        val sellerOrder = sampleOrder(OrderStatus.PAID)
        orders.saveAll(listOf(sellerOrder))
        assertEquals(sellerOrder.id, orderService.getSellerOrder(seller, sellerOrder.id).id)
        assertThrows(CommerceAccessDeniedException::class.java) { orderService.getSellerOrder(other, sellerOrder.id) }
        assertThrows(ResourceNotFoundException::class.java) { orderService.getSellerOrder(seller, UUID.randomUUID()) }
        assertThrows(CommerceAccessDeniedException::class.java) {
            orderService.updateSellerOrderStatus(other, sellerOrder.id, OrderStatus.IN_PROGRESS)
        }
        assertEquals(OrderStatus.IN_PROGRESS, orderService.updateSellerOrderStatus(seller, sellerOrder.id, OrderStatus.IN_PROGRESS).status)
        assertThrows(BusinessConflictException::class.java) {
            orderService.updateSellerOrderStatus(seller, sellerOrder.id, OrderStatus.PAID)
        }
        assertEquals(OrderStatus.COMPLETED, orderService.updateAdminOrderStatus(sellerOrder.id, OrderStatus.COMPLETED).status)
        assertThrows(BusinessConflictException::class.java) {
            orderService.updateAdminOrderStatus(sellerOrder.id, OrderStatus.IN_PROGRESS)
        }
        assertEquals(sellerOrder.id, orderService.getAdminOrder(sellerOrder.id).id)
        assertThrows(ResourceNotFoundException::class.java) { orderService.getAdminOrder(UUID.randomUUID()) }
        assertThrows(ResourceNotFoundException::class.java) { orderService.updateAdminOrderStatus(UUID.randomUUID(), OrderStatus.IN_PROGRESS) }
        assertTrue(orderService.hasProductOrders(product))
        assertFalse(orderService.hasProductOrders(missing))
        orderService.listBuyerOrders(buyer, commerce.domain.model.BuyerOrderQuery())
        orderService.listSellerOrders(seller, commerce.domain.model.SellerOrderQuery())
        orderService.listAdminOrders(commerce.domain.model.AdminOrderQuery())
        orderService.getSellerStats(seller)
    }

    private fun snapshot(
        id: UUID,
        owner: UUID,
        stock: Int,
        status: CartProductStatus = CartProductStatus.ACTIVE,
        available: Boolean = true,
        price: Long = 10,
    ) = CatalogProductSnapshot(id, owner, "Shop", "Item", price, stock, status, available, null)

    private fun sampleOrder(status: OrderStatus) = OrderModel(
        id = UUID.randomUUID(),
        orderNumber = "ORD-1",
        buyerId = buyer,
        sellerId = seller,
        sellerNameSnapshot = "Shop",
        totalAmount = 10,
        status = status,
        items = listOf(OrderItemModel(UUID.randomUUID(), product, "Item", 10, null, 1, 10)),
        createdAt = clock.instant(),
        updatedAt = clock.instant(),
    )

    private class DirectTx : TransactionRunner {
        override fun <T> inTransaction(block: () -> T): T = block()
    }

    private class MemoryCart : CartRepository {
        private val items = ConcurrentHashMap<Pair<UUID, UUID>, CartItemModel>()
        override fun findByBuyerId(buyerId: UUID) = items.values.filter { it.buyerId == buyerId }
        override fun findItem(buyerId: UUID, productId: UUID) = items[buyerId to productId]
        override fun addOrIncrement(buyerId: UUID, productId: UUID, quantityDelta: Int, now: Instant) {
            val current = items[buyerId to productId]
            items[buyerId to productId] = if (current == null) {
                CartItemModel(UUID.randomUUID(), buyerId, productId, quantityDelta, now, now)
            } else {
                current.copy(quantity = current.quantity + quantityDelta, updatedAt = now)
            }
        }
        var rejectUpdate = false
        override fun updateQuantity(buyerId: UUID, productId: UUID, quantity: Int, now: Instant): Boolean {
            if (rejectUpdate) return false
            val current = items[buyerId to productId] ?: return false
            items[buyerId to productId] = current.copy(quantity = quantity, updatedAt = now)
            return true
        }
        override fun deleteItem(buyerId: UUID, productId: UUID) = items.remove(buyerId to productId) != null
        override fun clear(buyerId: UUID) { items.keys.removeIf { it.first == buyerId } }
    }

    private class MemoryCatalog : CatalogProductLookup {
        private val data = ConcurrentHashMap<UUID, CatalogProductSnapshot>()
        var releaseFails = false
        var released = false
        fun put(snapshot: CatalogProductSnapshot) { data[snapshot.productId] = snapshot }
        fun remove(id: UUID) { data.remove(id) }
        override fun validateBatch(productIds: Collection<UUID>) = productIds.mapNotNull { id -> data[id]?.let { id to it } }.toMap()
        override fun reserveStock(items: List<StockChangeItem>) = Unit
        override fun releaseStock(items: List<StockChangeItem>) {
            released = true
            if (releaseFails) throw IllegalStateException("release failed")
        }
    }

    private class MemoryWallets : WalletRepository {
        private val data = ConcurrentHashMap<UUID, WalletModel>()
        override fun findOrCreate(buyerId: UUID, now: Instant) =
            data.getOrPut(buyerId) { WalletModel(buyerId, 0, 0, now) }
        override fun findOrCreateForUpdate(buyerId: UUID, now: Instant) = findOrCreate(buyerId, now)
        override fun updateBalance(buyerId: UUID, newBalance: Long, newVersion: Long, now: Instant): WalletModel {
            val updated = WalletModel(buyerId, newBalance, newVersion, now)
            data[buyerId] = updated
            return updated
        }
    }

    private class MemoryTx : BonusTransactionRepository {
        private val data = mutableListOf<BonusTransactionModel>()
        override fun save(transaction: BonusTransactionModel): BonusTransactionModel {
            data.add(transaction)
            return transaction
        }
        override fun findByBuyerId(buyerId: UUID, query: BonusTransactionQuery) =
            BonusTransactionPage(data.filter { it.buyerId == buyerId }, query.page, query.size, data.count { it.buyerId == buyerId }.toLong())
    }

    private class MemoryIdem : IdempotencyRepository {
        private val topups = ConcurrentHashMap<String, IdempotencyLookup<WalletTopUpResult>>()
        private val checkouts = ConcurrentHashMap<String, IdempotencyLookup<CheckoutResult>>()
        override fun findTopUp(key: String, actorId: UUID, operation: IdempotencyOperation) = topups["$operation:$actorId:$key"]
        override fun saveTopUp(key: String, actorId: UUID, operation: IdempotencyOperation, requestHash: String, result: WalletTopUpResult, now: Instant) {
            topups["$operation:$actorId:$key"] = IdempotencyLookup(requestHash, result)
        }
        override fun findCheckout(key: String, actorId: UUID) = checkouts["$actorId:$key"]
        override fun saveCheckout(key: String, actorId: UUID, requestHash: String, result: CheckoutResult, now: Instant) {
            checkouts["$actorId:$key"] = IdempotencyLookup(requestHash, result)
        }
    }

    private class MemoryOrders : OrderRepository {
        private val data = ConcurrentHashMap<UUID, OrderModel>()
        var failSave = false
        private var seq = 1
        override fun nextOrderNumber(now: Instant) = "ORD-${seq++}"
        override fun saveAll(orders: List<OrderModel>) {
            if (failSave) throw IllegalStateException("db down")
            orders.forEach { data[it.id] = it }
        }
        override fun findById(id: UUID) = data[id]
        override fun findByIdForUpdate(id: UUID) = data[id]
        override fun updateStatus(id: UUID, newStatus: OrderStatus, now: Instant): OrderModel {
            val updated = data.getValue(id).copy(status = newStatus, updatedAt = now)
            data[id] = updated
            return updated
        }
        override fun findBuyerOrders(buyerId: UUID, query: commerce.domain.model.BuyerOrderQuery) =
            commerce.domain.model.OrderPage(data.values.filter { it.buyerId == buyerId }, query.page, query.size, data.size.toLong())
        override fun findSellerOrders(sellerId: UUID, query: commerce.domain.model.SellerOrderQuery) =
            commerce.domain.model.OrderPage(data.values.filter { it.sellerId == sellerId }, query.page, query.size, data.size.toLong())
        override fun findAdminOrders(query: commerce.domain.model.AdminOrderQuery) =
            commerce.domain.model.OrderPage(data.values.toList(), query.page, query.size, data.size.toLong())
        override fun getSellerStats(sellerId: UUID) = commerce.domain.model.SellerOrderStats(0, 0, 0)
        override fun existsByProductId(productId: UUID) = data.values.any { order -> order.items.any { it.productId == productId } }
    }
}
