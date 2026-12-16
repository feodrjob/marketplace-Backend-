package catalog.domain.repository

import catalog.common.enums.ProductStatus
import catalog.domain.model.ProductModel
import java.util.UUID

data class ManagedProductFilter(
    val sellerIds: Set<UUID> = emptySet(),
    val categoryIds: Set<UUID> = emptySet(),
    val statuses: Set<ProductStatus> = emptySet(),
)

data class ManagedProductSlice(
    val items: List<ProductModel>,
    val total: Long,
)

/**
 * Порт товаров.
 *
 * <p>
 * Возвращает товары всех статусов. Публичный список оставляет только
 * [catalog.common.enums.ProductStatus.ACTIVE] в активной ветке категорий.
 * Запись кабинета идёт через [ProductCatalogStore].
 * </p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see catalog.domain.model.ProductModel
 */
interface ProductRepository {
    fun findAll(): List<ProductModel>

    fun findById(id: UUID): ProductModel?

    fun findAllByIds(ids: Collection<UUID>): List<ProductModel> = ids.mapNotNull { findById(it) }

    fun findManaged(filter: ManagedProductFilter, page: Int, size: Int): ManagedProductSlice {
        val matched = findAll().filter {
            (filter.sellerIds.isEmpty() || it.sellerId in filter.sellerIds) &&
                (filter.categoryIds.isEmpty() || it.categoryId in filter.categoryIds) &&
                (filter.statuses.isEmpty() || it.status in filter.statuses)
        }.sortedWith(compareByDescending<ProductModel> { it.createdAt }.thenBy { it.id })
        val offset = (page.toLong() * size).coerceAtMost(matched.size.toLong()).toInt()
        return ManagedProductSlice(matched.drop(offset).take(size), matched.size.toLong())
    }
}
