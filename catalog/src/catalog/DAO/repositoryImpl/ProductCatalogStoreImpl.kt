package catalog.DAO.repositoryImpl

import catalog.domain.model.ProductModel
import catalog.domain.repository.ProductCatalogStore
import catalog.infrastructure.search.ProductIndexEvent
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.util.UUID

/** Writes the domain-assigned UUID and image references in one transaction. */
@Repository
class ProductCatalogStoreImpl(private val jdbc: JdbcTemplate, private val events: ApplicationEventPublisher) : ProductCatalogStore {
    @Transactional
    override fun save(product: ProductModel) {
        jdbc.update("""INSERT INTO catalog.products(id,seller_id,category_id,title,description,price,status,created_at,updated_at)
            VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET category_id=EXCLUDED.category_id,
            title=EXCLUDED.title,description=EXCLUDED.description,price=EXCLUDED.price,
            status=EXCLUDED.status,updated_at=EXCLUDED.updated_at""",
            product.id, product.sellerId, product.categoryId, product.title, product.description,
            product.price, product.status.name, Timestamp.from(product.createdAt), Timestamp.from(product.updatedAt))
        jdbc.update("DELETE FROM catalog.product_images WHERE product_id=?", product.id)
        product.images.forEach { image ->
            jdbc.update("INSERT INTO catalog.product_images(product_id,media_id,sort_order) VALUES (?,?,?)",
                product.id, image.mediaId, image.sortOrder)
        }
        events.publishEvent(ProductIndexEvent.Saved(product.id, product.sellerId, product.categoryId,
            product.status, product.title, product.description, product.price, product.createdAt))
    }

    @Transactional
    override fun delete(id: UUID) {
        jdbc.update("DELETE FROM catalog.products WHERE id=?", id)
        events.publishEvent(ProductIndexEvent.Deleted(id))
    }
}
