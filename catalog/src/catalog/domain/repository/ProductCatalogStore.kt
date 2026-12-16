package catalog.domain.repository

import catalog.domain.model.ProductModel
import catalog.domain.model.StockReservationResult
import java.time.Instant
import java.util.UUID

/**
 * Порт записи ассортимента.
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see ProductRepository
 */
interface ProductCatalogStore {
    fun save(product: ProductModel)

    fun delete(id: UUID)

    /** Обновляет остаток товара и автоматически переводит ACTIVE/HIDDEN при пересечении нуля. */
    fun updateStock(productId: UUID, exactStock: Int?, delta: Int?, now: Instant): ProductModel

    /** Атомарно проверяет наличие/статус и списывает остатки по карте productId -> quantity. */
    fun reserveStock(
        items: Map<UUID, Int>,
        visibleCategoryIds: Set<UUID>,
        now: Instant,
    ): List<StockReservationResult>

    /** Возвращает списанный ранее остаток обратно на склад (компенсация / отмена заказа). */
    fun releaseStock(items: Map<UUID, Int>, now: Instant)
}
