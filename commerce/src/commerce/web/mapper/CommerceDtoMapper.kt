package commerce.web.mapper

import commerce.domain.model.BonusTransactionModel
import commerce.domain.model.BonusTransactionPage
import commerce.domain.model.CartItemView
import commerce.domain.model.CartView
import commerce.domain.model.CheckoutResult
import commerce.domain.model.OrderItemModel
import commerce.domain.model.OrderModel
import commerce.domain.model.OrderPage
import commerce.domain.model.SellerOrderStats
import commerce.domain.model.WalletModel
import commerce.domain.model.WalletTopUpResult
import commerce.web.dto.BonusTransactionPageResponse
import commerce.web.dto.BonusTransactionResponse
import commerce.web.dto.CartItemResponse
import commerce.web.dto.CartResponse
import commerce.web.dto.CheckoutResponse
import commerce.web.dto.OrderItemResponse
import commerce.web.dto.OrderPageResponse
import commerce.web.dto.OrderPaymentTransaction
import commerce.web.dto.OrderResponse
import commerce.web.dto.SellerOrderStatsResponse
import commerce.web.dto.TargetOrderStatus
import commerce.web.dto.WalletResponse
import commerce.web.dto.WalletTopUpResponse
import commerce.common.enums.OrderStatus
import org.springframework.stereotype.Component

@Component
class CommerceDtoMapper {
    fun toCartResponse(view: CartView): CartResponse = CartResponse(
        items = view.items.map(::toCartItemResponse),
        totalAmount = view.totalAmount,
        availableItemsCount = view.availableItemsCount,
        unavailableItemsCount = view.unavailableItemsCount,
        hasUnavailableItems = view.hasUnavailableItems,
    )

    private fun toCartItemResponse(item: CartItemView): CartItemResponse = CartItemResponse(
        id = item.id,
        productId = item.productId,
        sellerId = item.sellerId,
        companyName = item.companyName,
        title = item.title,
        price = item.price,
        imageMediaId = item.imageMediaId,
        quantity = item.quantity,
        availableStock = item.availableStock,
        subtotal = item.subtotal,
        productStatus = item.productStatus,
        available = item.available,
        unavailableReason = item.unavailableReason,
        createdAt = item.createdAt,
        updatedAt = item.updatedAt,
    )

    fun toWalletResponse(wallet: WalletModel): WalletResponse = WalletResponse(
        buyerId = wallet.buyerId,
        balance = wallet.balance,
        updatedAt = wallet.updatedAt,
    )

    fun toTransactionResponse(tx: BonusTransactionModel): BonusTransactionResponse = BonusTransactionResponse(
        id = tx.id,
        buyerId = tx.buyerId,
        amount = tx.amount,
        operationType = tx.operationType,
        orderId = tx.orderId,
        adminUserId = tx.adminUserId,
        reason = tx.reason,
        createdAt = tx.createdAt,
    )

    fun toTransactionPageResponse(page: BonusTransactionPage): BonusTransactionPageResponse = BonusTransactionPageResponse(
        items = page.items.map(::toTransactionResponse),
        page = page.page,
        size = page.size,
        total = page.total,
    )

    fun toWalletTopUpResponse(result: WalletTopUpResult): WalletTopUpResponse = WalletTopUpResponse(
        wallet = toWalletResponse(result.wallet),
        transaction = toTransactionResponse(result.transaction),
    )

    fun toCheckoutResponse(result: CheckoutResult): CheckoutResponse = CheckoutResponse(
        orders = result.orders.map(::toOrderResponse),
        totalPaid = result.totalPaid,
        remainingBalance = result.remainingBalance,
        transactions = result.transactions.map { OrderPaymentTransaction(it.orderId, it.transactionId) },
    )

    fun toOrderResponse(order: OrderModel): OrderResponse = OrderResponse(
        id = order.id,
        orderNumber = order.orderNumber,
        buyerId = order.buyerId,
        sellerId = order.sellerId,
        sellerNameSnapshot = order.sellerNameSnapshot,
        totalAmount = order.totalAmount,
        status = order.status,
        items = order.items.map(::toOrderItemResponse),
        createdAt = order.createdAt,
        updatedAt = order.updatedAt,
    )

    private fun toOrderItemResponse(item: OrderItemModel): OrderItemResponse = OrderItemResponse(
        id = item.id,
        productId = item.productId,
        titleSnapshot = item.titleSnapshot,
        priceSnapshot = item.priceSnapshot,
        imageMediaIdSnapshot = item.imageMediaIdSnapshot,
        quantity = item.quantity,
        subtotal = item.subtotal,
    )

    fun toOrderPageResponse(page: OrderPage): OrderPageResponse = OrderPageResponse(
        items = page.items.map(::toOrderResponse),
        page = page.page,
        size = page.size,
        total = page.total,
    )

    fun toSellerStatsResponse(stats: SellerOrderStats): SellerOrderStatsResponse = SellerOrderStatsResponse(
        completedOrders = stats.completedOrders,
        earnedAmount = stats.earnedAmount,
        activeOrders = stats.activeOrders,
    )

    fun toDomainStatus(target: TargetOrderStatus): OrderStatus = when (target) {
        TargetOrderStatus.IN_PROGRESS -> OrderStatus.IN_PROGRESS
        TargetOrderStatus.COMPLETED -> OrderStatus.COMPLETED
    }
}
