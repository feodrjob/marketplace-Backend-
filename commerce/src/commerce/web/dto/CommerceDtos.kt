package commerce.web.dto

import commerce.common.enums.BonusOperationType
import commerce.common.enums.CartProductStatus
import commerce.common.enums.OrderStatus
import commerce.common.enums.TopUpMethod
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant
import java.util.UUID

@Schema(requiredProperties = ["productId", "quantity"])
data class AddCartItemRequest(
    @field:Schema(types = ["string"], format = "uuid") val productId: UUID? = null,
    @field:Schema(minimum = "1", types = ["integer"], format = "int32") val quantity: Int? = null,
)

@Schema(requiredProperties = ["quantity"])
data class UpdateCartItemRequest(
    @field:Schema(minimum = "0", types = ["integer"], format = "int32") val quantity: Int? = null,
)

@Schema(
    requiredProperties = [
        "id", "productId", "sellerId", "companyName", "title", "price",
        "imageMediaId", "quantity", "availableStock", "subtotal", "productStatus", "available",
        "unavailableReason", "createdAt", "updatedAt",
    ],
)
data class CartItemResponse(
    val id: UUID,
    val productId: UUID,
    val sellerId: UUID?,
    val companyName: String?,
    val title: String?,
    @field:Schema(minimum = "1") val price: Long?,
    val imageMediaId: UUID?,
    @field:Schema(minimum = "1") val quantity: Int,
    val availableStock: Int?,
    @field:Schema(minimum = "1") val subtotal: Long?,
    val productStatus: CartProductStatus,
    val available: Boolean,
    val unavailableReason: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

@Schema(requiredProperties = ["items", "totalAmount", "availableItemsCount", "unavailableItemsCount", "hasUnavailableItems"])
data class CartResponse(
    val items: List<CartItemResponse>,
    @field:Schema(minimum = "0") val totalAmount: Long,
    @field:Schema(minimum = "0") val availableItemsCount: Int,
    @field:Schema(minimum = "0") val unavailableItemsCount: Int,
    val hasUnavailableItems: Boolean,
)

@Schema(requiredProperties = ["buyerId", "balance", "updatedAt"])
data class WalletResponse(
    val buyerId: UUID,
    @field:Schema(minimum = "0") val balance: Long,
    val updatedAt: Instant,
)

@Schema(requiredProperties = ["id", "buyerId", "amount", "operationType", "orderId", "adminUserId", "reason", "createdAt"])
data class BonusTransactionResponse(
    val id: UUID,
    val buyerId: UUID,
    val amount: Long,
    val operationType: BonusOperationType,
    val orderId: UUID?,
    val adminUserId: UUID?,
    val reason: String,
    val createdAt: Instant,
)

@Schema(requiredProperties = ["items", "page", "size", "total"])
data class BonusTransactionPageResponse(
    val items: List<BonusTransactionResponse>,
    @field:Schema(minimum = "0") val page: Int,
    @field:Schema(minimum = "1", maximum = "100") val size: Int,
    @field:Schema(minimum = "0") val total: Long,
)

@Schema(requiredProperties = ["amount", "method"])
data class SelfTopUpWalletRequest(
    @field:Schema(minimum = "1", maximum = "50000", types = ["integer"], format = "int64") val amount: Long? = null,
    @field:Schema(types = ["string"]) val method: TopUpMethod? = null,
)

@Schema(requiredProperties = ["amount", "reason"])
data class TopUpWalletRequest(
    @field:Schema(minimum = "1", maximum = "50000", types = ["integer"], format = "int64") val amount: Long? = null,
    @field:Schema(minLength = 1, types = ["string"]) val reason: String? = null,
)

@Schema(requiredProperties = ["wallet", "transaction"])
data class WalletTopUpResponse(
    val wallet: WalletResponse,
    val transaction: BonusTransactionResponse,
)

data class CheckoutRequest(
    @field:Schema(minimum = "1") val expectedTotalAmount: Long? = null,
)

@Schema(requiredProperties = ["orderId", "transactionId"])
data class OrderPaymentTransaction(
    val orderId: UUID,
    val transactionId: UUID,
)

@Schema(requiredProperties = ["orders", "totalPaid", "remainingBalance", "transactions"])
data class CheckoutResponse(
    val orders: List<OrderResponse>,
    @field:Schema(minimum = "1") val totalPaid: Long,
    @field:Schema(minimum = "0") val remainingBalance: Long,
    val transactions: List<OrderPaymentTransaction>,
)

@Schema(requiredProperties = ["id", "productId", "titleSnapshot", "priceSnapshot", "imageMediaIdSnapshot", "quantity", "subtotal"])
data class OrderItemResponse(
    val id: UUID,
    val productId: UUID,
    val titleSnapshot: String,
    @field:Schema(minimum = "1") val priceSnapshot: Long,
    val imageMediaIdSnapshot: UUID?,
    @field:Schema(minimum = "1") val quantity: Int,
    @field:Schema(minimum = "1") val subtotal: Long,
)

@Schema(
    requiredProperties = [
        "id", "orderNumber", "buyerId", "sellerId", "sellerNameSnapshot",
        "totalAmount", "status", "items", "createdAt", "updatedAt",
    ],
)
data class OrderResponse(
    val id: UUID,
    val orderNumber: String,
    val buyerId: UUID,
    val sellerId: UUID,
    val sellerNameSnapshot: String?,
    @field:Schema(minimum = "1") val totalAmount: Long,
    val status: OrderStatus,
    val items: List<OrderItemResponse>,
    val createdAt: Instant,
    val updatedAt: Instant,
)

@Schema(requiredProperties = ["items", "page", "size", "total"])
data class OrderPageResponse(
    val items: List<OrderResponse>,
    @field:Schema(minimum = "0") val page: Int,
    @field:Schema(minimum = "1", maximum = "100") val size: Int,
    @field:Schema(minimum = "0") val total: Long,
)

enum class TargetOrderStatus {
    IN_PROGRESS,
    COMPLETED,
}

@Schema(requiredProperties = ["status"])
data class UpdateOrderStatusRequest(
    @field:Schema(types = ["string"]) val status: TargetOrderStatus? = null,
)

@Schema(requiredProperties = ["completedOrders", "earnedAmount", "activeOrders"])
data class SellerOrderStatsResponse(
    @field:Schema(minimum = "0") val completedOrders: Long,
    @field:Schema(minimum = "0") val earnedAmount: Long,
    @field:Schema(minimum = "0") val activeOrders: Long,
)
