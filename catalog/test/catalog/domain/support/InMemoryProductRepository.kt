package catalog.domain.support

import catalog.domain.model.ProductModel
import catalog.domain.repository.ProductCatalogStore
import catalog.domain.repository.ProductRepository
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

    override fun findAll(): List<ProductModel> = products.values.toList()

    override fun findById(id: UUID): ProductModel? = products[id]
}
