package catalog.domain.service

import catalog.domain.model.ValidatedProduct
import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.ProductRepository
import catalog.domain.repository.SellerShopLookup
import java.util.UUID

/** Пакетная проверка актуальных цен, статусов, видимости категорий и магазинов продавцов для Commerce. */
class InternalProductValidationService(
    private val products: ProductRepository,
    private val categories: CategoryRepository,
    private val sellerShops: SellerShopLookup,
    private val visibility: CategoryVisibility = CategoryVisibility(),
) {
    fun validateBatch(productIds: Collection<UUID>): List<ValidatedProduct> {
        val uniqueIds = productIds.distinct()
        if (uniqueIds.isEmpty()) return emptyList()

        val found = products.findAllByIds(uniqueIds)
        if (found.isEmpty()) return emptyList()

        val categoriesById = visibility.index(categories.findAll())
        val productsById = found.associateBy { it.id }
        val shops = found.map { it.sellerId }.distinct().associateWith { sellerShops.findBySellerId(it) }

        return uniqueIds.mapNotNull { id ->
            val product = productsById[id] ?: return@mapNotNull null
            val categoryVisible = visibility.isVisible(categoriesById[product.categoryId], categoriesById)
            val shop = shops[product.sellerId]
            ValidatedProduct(
                productId = product.id,
                sellerId = product.sellerId,
                companyName = shop?.companyName,
                title = product.title,
                price = product.price,
                status = product.status,
                available = product.isActive() && categoryVisible,
                imageMediaId = product.images.firstOrNull()?.mediaId,
            )
        }
    }
}
