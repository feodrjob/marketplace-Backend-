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
    val status: ProductStatus,
    val available: Boolean,
    val imageMediaId: UUID?,
)
