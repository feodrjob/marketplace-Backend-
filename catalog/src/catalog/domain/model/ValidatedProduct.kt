package catalog.domain.model

import catalog.common.enums.ProductStatus
import java.util.UUID

/** Снимок товара каталога для проверки корзины и чекаута в Commerce. */
data class ValidatedProduct(
    val productId: UUID,
    val sellerId: UUID,
    val companyName: String?,
    val title: String,
    val price: Long,
    val stock: Int,
    val status: ProductStatus,
    val available: Boolean,
    val imageMediaId: UUID?,
)

/** Элемент запроса резервирования или возврата остатка товара. */
data class StockAdjustmentItem(
    val productId: UUID,
    val quantity: Int,
)

/** Итог списания остатка по одной позиции товара. */
data class StockReservationResult(
    val productId: UUID,
    val remainingStock: Int,
    val status: ProductStatus,
)
