package commerce.domain.service

import commerce.common.enums.BonusOperationType
import commerce.common.enums.CartProductStatus
import commerce.common.enums.OrderStatus
import commerce.common.enums.TopUpMethod
import commerce.domain.model.CatalogProductSnapshot
import commerce.domain.support.DirectTransactionRunner
import commerce.domain.support.InMemoryBonusTransactionRepository
import commerce.domain.support.InMemoryCartRepository
import commerce.domain.support.InMemoryCatalogProductLookup
import commerce.domain.support.InMemoryIdempotencyRepository
import commerce.domain.support.InMemoryOrderRepository
import commerce.domain.support.InMemoryWalletRepository
import commerce.exception.BusinessConflictException
import commerce.exception.CommerceAccessDeniedException
import commerce.exception.FieldValidationException
import commerce.exception.ResourceNotFoundException
import commerce.exception.ValidationBusinessException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class CommerceDomainServicesTest {
    private lateinit var cartRepo: InMemoryCartRepository
    private lateinit var walletRepo: InMemoryWalletRepository
    private lateinit var txRepo: InMemoryBonusTransactionRepository
    private lateinit var orderRepo: InMemoryOrderRepository
    private lateinit var idempotencyRepo: InMemoryIdempotencyRepository
    private lateinit var catalog: InMemoryCatalogProductLookup
    private lateinit var cartService: CartService
    private lateinit var walletService: WalletService
    private lateinit var checkoutService: CheckoutService
    private lateinit var orderService: OrderService

    private val buyerId = UUID.randomUUID()
    private val sellerA = UUID.randomUUID()
    private val sellerB = UUID.randomUUID()
    private val adminId = UUID.randomUUID()
    private val productA = UUID.randomUUID()
    private val productB = UUID.randomUUID()
    private val mediaA = UUID.randomUUID()
    private val clock = Clock.fixed(Instant.parse("2026-12-16T00:00:00Z"), ZoneOffset.UTC)

    @BeforeEach
    fun setUp() {
        cartRepo = InMemoryCartRepository()
        walletRepo = InMemoryWalletRepository()
        txRepo = InMemoryBonusTransactionRepository()
        orderRepo = InMemoryOrderRepository()
        idempotencyRepo = InMemoryIdempotencyRepository()
        catalog = InMemoryCatalogProductLookup()
        val txRunner = DirectTransactionRunner()

        cartService = CartService(cartRepo, catalog, clock)
        walletService = WalletService(walletRepo, txRepo, idempotencyRepo, txRunner, clock)
        checkoutService = CheckoutService(cartRepo, walletRepo, txRepo, orderRepo, idempotencyRepo, catalog, txRunner, clock = clock)
        orderService = OrderService(orderRepo, walletRepo, txRepo, catalog, txRunner, clock)

        catalog.put(CatalogProductSnapshot(productA, sellerA, "Shop A", "Item A", 300, 10, CartProductStatus.ACTIVE, true, mediaA))
        catalog.put(CatalogProductSnapshot(productB, sellerB, "Shop B", "Item B", 200, 10, CartProductStatus.ACTIVE, true, null))
    }

    @Test
    fun cartAddIncrementUpdateDeleteAndUnavailableFlags() {
        val added = cartService.addItem(buyerId, productA, 2)
        assertEquals(600L, added.totalAmount)
        assertEquals(mediaA, added.items[0].imageMediaId)

        val incremented = cartService.addItem(buyerId, productA, 1)
        assertEquals(1, incremented.items.size)
        assertEquals(3, incremented.items[0].quantity)
        assertEquals(900L, incremented.totalAmount)

        // Hide product A and delete product B after adding
        cartService.addItem(buyerId, productB, 1)
        catalog.put(CatalogProductSnapshot(productA, sellerA, "Shop A", "Item A", 300, 10, CartProductStatus.HIDDEN, false, mediaA))
        catalog.remove(productB)

        val view = cartService.getCart(buyerId)
        assertTrue(view.hasUnavailableItems)
        assertEquals(0, view.availableItemsCount)
        assertEquals(2, view.unavailableItemsCount)
        assertEquals(0L, view.totalAmount)
        val itemA = view.items.first { it.productId == productA }
        val itemB = view.items.first { it.productId == productB }
        assertEquals(CartProductStatus.HIDDEN, itemA.productStatus)
        assertEquals(CartProductStatus.DELETED, itemB.productStatus)
        assertNull(itemB.price)

        // Setting quantity to 0 deletes item
        val afterZero = cartService.updateQuantity(buyerId, productA, 0)
        assertEquals(1, afterZero.items.size)
        assertThrows(ResourceNotFoundException::class.java) { cartService.removeItem(buyerId, productA) }
    }

    @Test
    fun cartRejectsSelfPurchaseAndInactiveProducts() {
        val ownProduct = UUID.randomUUID()
        catalog.put(CatalogProductSnapshot(ownProduct, buyerId, "Own Shop", "Self", 100, 10, CartProductStatus.ACTIVE, true, null))
        assertThrows(FieldValidationException::class.java) { cartService.addItem(buyerId, ownProduct, 1) }

        val hidden = UUID.randomUUID()
        catalog.put(CatalogProductSnapshot(hidden, sellerA, "Shop A", "Hidden", 100, 0, CartProductStatus.HIDDEN, false, null))
        assertThrows(FieldValidationException::class.java) { cartService.addItem(buyerId, hidden, 1) }
        assertThrows(ResourceNotFoundException::class.java) { cartService.addItem(buyerId, UUID.randomUUID(), 1) }
    }

    @Test
    fun enforcesStockLimitsInCartCheckoutAndCancelRelease() {
        catalog.put(CatalogProductSnapshot(productA, sellerA, "Shop A", "Арбуз", 300, 3, CartProductStatus.ACTIVE, true, mediaA))

        assertThrows(FieldValidationException::class.java) { cartService.addItem(buyerId, productA, 4) }
        val added = cartService.addItem(buyerId, productA, 2)
        assertEquals(3, added.items[0].availableStock)
        assertThrows(FieldValidationException::class.java) { cartService.addItem(buyerId, productA, 2) }
        assertThrows(FieldValidationException::class.java) { cartService.updateQuantity(buyerId, productA, 4) }

        // Put all 3 remaining units into cart and buy them out
        cartService.updateQuantity(buyerId, productA, 3)
        walletService.selfTopUp(buyerId, "topup-stock", 5000L, TopUpMethod.FAKE_SBP)
        val checkout = checkoutService.checkout(buyerId, "chk-stock", null)
        assertEquals(900L, checkout.totalPaid)

        // Stock hit 0 and became HIDDEN in catalog
        val depleted = catalog.products[productA]!!
        assertEquals(0, depleted.stock)
        assertEquals(CartProductStatus.HIDDEN, depleted.status)
        assertFalse(depleted.available)

        // Cancelling the order restores stock and re-activates visibility
        val cancelled = orderService.cancelOrder(buyerId, checkout.orders[0].id)
        assertEquals(OrderStatus.CANCELLED, cancelled.status)
        val restored = catalog.products[productA]!!
        assertEquals(3, restored.stock)
        assertEquals(CartProductStatus.ACTIVE, restored.status)
        assertTrue(restored.available)
    }

    @Test
    fun walletEnforcesLimitsSelfTopUpRestrictionAndIdempotency() {
        assertEquals(0L, walletService.getWallet(buyerId).balance)

        val selfKey = UUID.randomUUID().toString()
        val first = walletService.selfTopUp(buyerId, selfKey, 1000L, TopUpMethod.FAKE_SBP)
        assertEquals(1000L, first.wallet.balance)
        assertEquals(BonusOperationType.SELF_TOPUP, first.transaction.operationType)

        val repeated = walletService.selfTopUp(buyerId, selfKey, 1000L, TopUpMethod.FAKE_SBP)
        assertEquals(first.transaction.id, repeated.transaction.id)
        assertEquals(1000L, walletService.getWallet(buyerId).balance)

        assertThrows(BusinessConflictException::class.java) {
            walletService.selfTopUp(buyerId, selfKey, 2000L, TopUpMethod.FAKE_SBP)
        }
        assertThrows(FieldValidationException::class.java) {
            walletService.selfTopUp(buyerId, UUID.randomUUID().toString(), 50_001L, TopUpMethod.FAKE_SBP)
        }
        assertThrows(CommerceAccessDeniedException::class.java) {
            walletService.adminTopUp(adminId, adminId, UUID.randomUUID().toString(), 500L, "Self")
        }
        assertThrows(FieldValidationException::class.java) {
            walletService.adminTopUp(adminId, buyerId, UUID.randomUUID().toString(), 50_001L, "   ")
        }
    }

    @Test
    fun checkoutSplitsOrdersPreservesSnapshotsAndIsIdempotentAfterCartClear() {
        walletService.adminTopUp(adminId, buyerId, UUID.randomUUID().toString(), 1500L, "Welcome")
        cartService.addItem(buyerId, productA, 2) // 600
        cartService.addItem(buyerId, productB, 1) // 200

        // Expected total mismatch -> 409 without side effects
        assertThrows(BusinessConflictException::class.java) {
            checkoutService.checkout(buyerId, UUID.randomUUID().toString(), 700L)
        }
        assertEquals(1500L, walletService.getWallet(buyerId).balance)
        assertEquals(2, cartService.getCart(buyerId).items.size)

        val key = UUID.randomUUID().toString()
        val result = checkoutService.checkout(buyerId, key, 800L)
        assertEquals(2, result.orders.size)
        assertEquals(800L, result.totalPaid)
        assertEquals(700L, result.remainingBalance)
        assertEquals(2, result.transactions.size)
        assertTrue(cartService.getCart(buyerId).items.isEmpty())
        assertTrue(orderRepo.existsByProductId(productA))
        assertTrue(orderRepo.existsByProductId(productB))

        // Retry with same key even when cart is now empty (TC-08) -> returns cached result
        val retry = checkoutService.checkout(buyerId, key, 800L)
        assertEquals(result.orders.map { it.id }, retry.orders.map { it.id })
        assertEquals(700L, walletService.getWallet(buyerId).balance)

        // Check balance == sum(journal) (R-14)
        assertEquals(walletService.getWallet(buyerId).balance, txRepo.all.filter { it.buyerId == buyerId }.sumOf { it.amount })
    }

    @Test
    fun checkoutRejectsEmptyCartAndInsufficientBalance() {
        assertThrows(ValidationBusinessException::class.java) {
            checkoutService.checkout(buyerId, UUID.randomUUID().toString(), null)
        }
        cartService.addItem(buyerId, productA, 1)
        assertThrows(ValidationBusinessException::class.java) {
            checkoutService.checkout(buyerId, UUID.randomUUID().toString(), null)
        }
    }

    @Test
    fun orderCancellationRefundsOnlyTargetSplitOrderAndEnforcesTransitions() {
        walletService.selfTopUp(buyerId, UUID.randomUUID().toString(), 1000L, TopUpMethod.FAKE_SBP)
        cartService.addItem(buyerId, productA, 2) // 600 (sellerA)
        cartService.addItem(buyerId, productB, 1) // 200 (sellerB)
        val checkout = checkoutService.checkout(buyerId, UUID.randomUUID().toString(), null)
        val orderA = checkout.orders.first { it.sellerId == sellerA }
        val orderB = checkout.orders.first { it.sellerId == sellerB }

        // Seller A moves PAID -> IN_PROGRESS, buyer cancels orderA
        val inProgressA = orderService.updateSellerOrderStatus(sellerA, orderA.id, OrderStatus.IN_PROGRESS)
        assertEquals(OrderStatus.IN_PROGRESS, inProgressA.status)

        val cancelledA = orderService.cancelOrder(buyerId, orderA.id)
        assertEquals(OrderStatus.CANCELLED, cancelledA.status)
        assertEquals(800L, walletService.getWallet(buyerId).balance) // 200 + 600
        assertEquals(OrderStatus.PAID, orderService.getBuyerOrder(buyerId, orderB.id).status)

        // Repeat cancel -> 409 without double refund
        assertThrows(BusinessConflictException::class.java) { orderService.cancelOrder(buyerId, orderA.id) }
        assertEquals(800L, walletService.getWallet(buyerId).balance)

        // Seller B completes orderB, buyer cannot cancel COMPLETED
        assertThrows(BusinessConflictException::class.java) {
            orderService.updateSellerOrderStatus(sellerB, orderB.id, OrderStatus.COMPLETED)
        }
        orderService.updateSellerOrderStatus(sellerB, orderB.id, OrderStatus.IN_PROGRESS)
        val completedB = orderService.updateSellerOrderStatus(sellerB, orderB.id, OrderStatus.COMPLETED)
        assertEquals(OrderStatus.COMPLETED, completedB.status)
        assertThrows(BusinessConflictException::class.java) { orderService.cancelOrder(buyerId, orderB.id) }

        val statsB = orderService.getSellerStats(sellerB)
        assertEquals(1L, statsB.completedOrders)
        assertEquals(200L, statsB.earnedAmount)
        assertEquals(0L, statsB.activeOrders)
        assertFalse(orderService.hasProductOrders(UUID.randomUUID()))
        assertEquals(walletService.getWallet(buyerId).balance, txRepo.all.filter { it.buyerId == buyerId }.sumOf { it.amount })
    }
}
