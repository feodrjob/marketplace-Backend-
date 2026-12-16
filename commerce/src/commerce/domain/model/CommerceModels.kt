package commerce.domain.model

import commerce.common.enums.BonusOperationType
import commerce.common.enums.CartProductStatus
import commerce.common.enums.CommerceRole
import commerce.common.enums.OrderStatus
import java.time.Instant
import java.util.UUID

data class CommerceActor(
    val id: UUID,
    val role: CommerceRole,
)

data class CatalogProductSnapshot(
    val productId: UUID,
    val sellerId: UUID,
    val companyName: String?,
    val title: String,
    val price: Long,
    val stock: Int,
    val status: CartProductStatus,
    val available: Boolean,
    val imageMediaId: UUID?,
)

data class StockChangeItem(
    val productId: UUID,
    val quantity: Int,
)

data class CartItemModel(
    val id: UUID,
    val buyerId: UUID,
    val productId: UUID,
    val quantity: Int,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class CartItemView(
    val id: UUID,
    val productId: UUID,
    val sellerId: UUID?,
    val companyName: String?,
    val title: String?,
    val price: Long?,
    val imageMediaId: UUID?,
    val quantity: Int,
    val availableStock: Int?,
    val subtotal: Long?,
    val productStatus: CartProductStatus,
    val available: Boolean,
    val unavailableReason: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class CartView(
    val items: List<CartItemView>,
    val totalAmount: Long,
    val availableItemsCount: Int,
    val unavailableItemsCount: Int,
    val hasUnavailableItems: Boolean,
)

data class WalletModel(
    val buyerId: UUID,
    val balance: Long,
    val version: Long,
    val updatedAt: Instant,
)

data class BonusTransactionModel(
    val id: UUID,
    val buyerId: UUID,
    val amount: Long,
    val operationType: BonusOperationType,
    val orderId: UUID?,
    val adminUserId: UUID?,
    val reason: String,
    val idempotencyKey: String?,
    val createdAt: Instant,
)

data class BonusTransactionQuery(
    val operationTypes: Set<BonusOperationType> = emptySet(),
    val page: Int = 0,
    val size: Int = 20,
)

data class BonusTransactionPage(
    val items: List<BonusTransactionModel>,
    val page: Int,
    val size: Int,
    val total: Long,
)

data class WalletTopUpResult(
    val wallet: WalletModel,
    val transaction: BonusTransactionModel,
)

data class OrderItemModel(
    val id: UUID,
    val productId: UUID,
    val titleSnapshot: String,
    val priceSnapshot: Long,
    val imageMediaIdSnapshot: UUID?,
    val quantity: Int,
    val subtotal: Long,
)

data class OrderModel(
    val id: UUID,
    val orderNumber: String,
    val buyerId: UUID,
    val sellerId: UUID,
    val sellerNameSnapshot: String?,
    val totalAmount: Long,
    val status: OrderStatus,
    val items: List<OrderItemModel>,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class OrderPaymentRef(
    val orderId: UUID,
    val transactionId: UUID,
)

data class CheckoutResult(
    val orders: List<OrderModel>,
    val totalPaid: Long,
    val remainingBalance: Long,
    val transactions: List<OrderPaymentRef>,
)

enum class OrderSort {
    CREATED_AT_DESC,
    CREATED_AT_ASC,
    TOTAL_AMOUNT_DESC,
    TOTAL_AMOUNT_ASC,
}

data class BuyerOrderQuery(
    val q: String? = null,
    val statuses: Set<OrderStatus> = emptySet(),
    val sort: OrderSort = OrderSort.CREATED_AT_DESC,
    val page: Int = 0,
    val size: Int = 20,
)

data class SellerOrderQuery(
    val statuses: Set<OrderStatus> = emptySet(),
    val sort: OrderSort = OrderSort.CREATED_AT_DESC,
    val page: Int = 0,
    val size: Int = 20,
)

data class AdminOrderQuery(
    val sellerIds: Set<UUID> = emptySet(),
    val buyerIds: Set<UUID> = emptySet(),
    val statuses: Set<OrderStatus> = emptySet(),
    val createdFrom: Instant? = null,
    val createdTo: Instant? = null,
    val sort: OrderSort = OrderSort.CREATED_AT_DESC,
    val page: Int = 0,
    val size: Int = 20,
)

data class OrderPage(
    val items: List<OrderModel>,
    val page: Int,
    val size: Int,
    val total: Long,
)

data class SellerOrderStats(
    val completedOrders: Long,
    val earnedAmount: Long,
    val activeOrders: Long,
)

data class IdempotencyLookup<T>(
    val requestHash: String,
    val result: T,
)
