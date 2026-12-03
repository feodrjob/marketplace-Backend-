package catalog.domain.model

import java.util.UUID

/**
 * Итог удаления товара.
 *
 * <p>
 * Если заказов нет, запись исчезает. Если заказы есть, запись остаётся
 * в [catalog.common.enums.ProductStatus.ARCHIVED], а [conflict] объясняет отказ от физического удаления.
 * </p>
 *
 * @param productId идентификатор товара
 * @param product архивная запись или `null`, если строка удалена
 * @param conflict текст конфликта или `null`, если удаление физическое
 * @since 0.0.1
 * @author lllnightlll
 * @see ProductModel
 */
class ProductRemoval(
    val productId: UUID,
    val product: ProductModel?,
    val conflict: String?,
) {
    val removed: Boolean = product == null

    companion object {
        const val ORDERED = "Product is referenced by orders"

        fun deleted(productId: UUID): ProductRemoval = ProductRemoval(productId, null, null)

        fun archived(product: ProductModel): ProductRemoval = ProductRemoval(product.id, product, ORDERED)
    }
}
