package catalog.domain.repository

import catalog.domain.model.ProductModel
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
}
