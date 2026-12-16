package catalog.domain.service

import catalog.domain.model.StockAdjustmentItem
import catalog.domain.model.StockReservationResult
import catalog.domain.model.ValidatedProduct
import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.ProductCatalogStore
import catalog.domain.repository.ProductRepository
import catalog.domain.repository.SellerShopLookup
import catalog.exception.InvalidCatalogQueryException
import java.time.Clock
import java.util.UUID

/** Пакетная проверка остатков/цен/статусов и управление резервированием остатков для Commerce. */
class InternalProductValidationService(
    private val products: ProductRepository,
    private val categories: CategoryRepository,
    private val sellerShops: SellerShopLookup,
    private val visibility: CategoryVisibility = CategoryVisibility(),
    private val storedProducts: ProductCatalogStore? = null,
    private val clock: Clock = Clock.systemUTC(),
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
                stock = product.stock,
                status = product.status,
                available = product.isActive() && categoryVisible && product.stock > 0,
                imageMediaId = product.images.firstOrNull()?.mediaId,
            )
        }
    }

    fun reserveStock(items: List<StockAdjustmentItem>): List<StockReservationResult> {
        val store = checkNotNull(storedProducts) { "ProductCatalogStore is required for reserveStock" }
        val merged = mergeItems(items)
        val visibleCategoryIds = visibility.visible(categories.findAll()).map { it.id }.toSet()
        return store.reserveStock(merged, visibleCategoryIds, clock.instant())
    }

    fun releaseStock(items: List<StockAdjustmentItem>) {
        val store = checkNotNull(storedProducts) { "ProductCatalogStore is required for releaseStock" }
        val merged = mergeItems(items)
        store.releaseStock(merged, clock.instant())
    }

    private fun mergeItems(items: List<StockAdjustmentItem>): Map<UUID, Int> {
        if (items.isEmpty()) {
            throw InvalidCatalogQueryException("Field items must not be empty")
        }
        val merged = linkedMapOf<UUID, Int>()
        for (item in items) {
            if (item.quantity <= 0) {
                throw InvalidCatalogQueryException("Stock quantity must be positive")
            }
            merged[item.productId] = Math.addExact(merged[item.productId] ?: 0, item.quantity)
        }
        return merged
    }
}
