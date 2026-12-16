package catalog.domain.support

import catalog.common.enums.ProductStatus
import catalog.domain.model.ProductModel
import catalog.domain.model.StockReservationResult
import catalog.domain.repository.ProductCatalogStore
import catalog.domain.repository.ProductRepository
import catalog.exception.InvalidProductCommandException
import catalog.exception.ManagedProductNotFoundException
import catalog.exception.ProductArchivedException
import catalog.exception.ProductStockConflictException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Память для тестов витрины.
 *
 * <p>Хранит товары всех статусов. Отбор для гостя делает сервис.</p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see ProductRepository
 * @see ProductCatalogStore
 */
class InMemoryProductRepository : ProductRepository, ProductCatalogStore {
    private val products = ConcurrentHashMap<UUID, ProductModel>()

    override fun save(product: ProductModel) {
        products[product.id] = product
    }

    override fun delete(id: UUID) {
        products.remove(id)
    }

    @Synchronized
    override fun updateStock(productId: UUID, exactStock: Int?, delta: Int?, now: Instant): ProductModel {
        val current = products[productId] ?: throw ManagedProductNotFoundException()
        if (current.status == ProductStatus.ARCHIVED) {
            throw ProductArchivedException()
        }
        val newStock = exactStock ?: Math.addExact(current.stock, delta ?: 0)
        if (newStock < ProductModel.MIN_STOCK) {
            throw InvalidProductCommandException(InvalidProductCommandException.STOCK)
        }
        val newStatus = when {
            newStock == 0 && current.status == ProductStatus.ACTIVE -> ProductStatus.HIDDEN
            current.stock == 0 && newStock > 0 && current.status == ProductStatus.HIDDEN -> ProductStatus.ACTIVE
            else -> current.status
        }
        val updated = copyWith(current, newStatus, newStock, now)
        products[productId] = updated
        return updated
    }

    @Synchronized
    override fun reserveStock(
        items: Map<UUID, Int>,
        visibleCategoryIds: Set<UUID>,
        now: Instant,
    ): List<StockReservationResult> {
        for ((productId, qty) in items) {
            val product = products[productId]
                ?: throw ProductStockConflictException("Товар $productId не найден в каталоге")
            if (product.status != ProductStatus.ACTIVE || product.categoryId !in visibleCategoryIds) {
                throw ProductStockConflictException("Товар '${product.title}' недоступен для покупки")
            }
            if (product.stock < qty) {
                throw ProductStockConflictException("Недостаточно товара '${product.title}' на складе")
            }
        }
        return items.map { (productId, qty) ->
            val current = products.getValue(productId)
            val remaining = current.stock - qty
            val nextStatus = if (remaining == 0) ProductStatus.HIDDEN else ProductStatus.ACTIVE
            products[productId] = copyWith(current, nextStatus, remaining, now)
            StockReservationResult(productId, remaining, nextStatus)
        }
    }

    @Synchronized
    override fun releaseStock(items: Map<UUID, Int>, now: Instant) {
        for ((productId, qty) in items) {
            val current = products[productId] ?: continue
            val newStock = current.stock + qty
            val nextStatus = if (current.status == ProductStatus.HIDDEN && current.stock == 0 && newStock > 0) {
                ProductStatus.ACTIVE
            } else {
                current.status
            }
            products[productId] = copyWith(current, nextStatus, newStock, now)
        }
    }

    private fun copyWith(current: ProductModel, status: ProductStatus, stock: Int, now: Instant) = ProductModel(
        id = current.id,
        sellerId = current.sellerId,
        categoryId = current.categoryId,
        title = current.title,
        description = current.description,
        price = current.price,
        status = status,
        stock = stock,
        images = current.images,
        createdAt = current.createdAt,
        updatedAt = now,
    )

    override fun findAll(): List<ProductModel> = products.values.toList()

    override fun findById(id: UUID): ProductModel? = products[id]
}
