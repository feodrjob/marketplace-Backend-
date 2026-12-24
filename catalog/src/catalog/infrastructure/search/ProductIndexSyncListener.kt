package catalog.infrastructure.search

import catalog.common.enums.ProductStatus
import catalog.domain.model.CategoryModel
import catalog.domain.service.CategoryVisibility
import catalog.infrastructure.persistence.entity.ProductEntity
import catalog.infrastructure.persistence.repository.CategoryRepository as JpaCategoryRepository
import jakarta.persistence.PostPersist
import jakarta.persistence.PostRemove
import jakarta.persistence.PostUpdate
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import java.time.Instant
import java.util.UUID

/**
 * События синхронизации индекса Elasticsearch после коммита в PostgreSQL.
 */
sealed interface ProductIndexEvent {
    data class Saved(
        val id: UUID,
        val sellerId: UUID,
        val categoryId: UUID,
        val status: ProductStatus,
        val title: String,
        val description: String?,
        val price: Long,
        val stock: Int = 0,
        val createdAt: Instant,
        val ratingAvg: Double = 0.0,
        val reviewsCount: Int = 0,
    ) : ProductIndexEvent

    data class Deleted(val productId: UUID) : ProductIndexEvent
}

/**
 * JPA-слушатель сущности товара, публикующий события индексации при сохранении и удалении.
 */
@Component
class ProductIndexEntityListener {

    @PostPersist
    @PostUpdate
    fun onSaved(entity: ProductEntity) {
        val publisher = eventPublisher ?: return
        val id = entity.id ?: return
        val createdAt = entity.createdAt ?: Instant.now()
        publisher.publishEvent(
            ProductIndexEvent.Saved(
                id = id,
                sellerId = entity.sellerId,
                categoryId = entity.categoryId,
                status = entity.status,
                title = entity.title,
                description = entity.description,
                price = entity.price,
                stock = entity.stock,
                ratingAvg = entity.ratingAvg,
                reviewsCount = entity.reviewsCount,
                createdAt = createdAt,
            )
        )
    }

    @PostRemove
    fun onDeleted(entity: ProductEntity) {
        val publisher = eventPublisher ?: return
        val id = entity.id ?: return
        publisher.publishEvent(ProductIndexEvent.Deleted(id))
    }

    @Autowired
    fun setApplicationEventPublisher(publisher: ApplicationEventPublisher) {
        eventPublisher = publisher
    }

    companion object {
        @Volatile
        private var eventPublisher: ApplicationEventPublisher? = null
    }
}

/**
 * Синхронизирует индекс `products` в Elasticsearch после успешного коммита в PostgreSQL.
 */
@Component
@ConditionalOnProperty(name = ["catalog.search.sync-enabled"], havingValue = "true", matchIfMissing = true)
class ProductIndexSyncListener(
    private val categories: JpaCategoryRepository,
    private val index: ElasticsearchProductIndexRepository,
) {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    fun onProductSaved(event: ProductIndexEvent.Saved) {
        val allCategories = categories.findAll().map { entity ->
            CategoryModel(
                id = checkNotNull(entity.id),
                parentId = entity.parentId,
                name = entity.name,
                slug = entity.slug,
                sortOrder = entity.sortOrder,
                active = entity.isActive,
            )
        }
        val categoriesById = allCategories.associateBy { it.id }
        val category = checkNotNull(categoriesById[event.categoryId]) {
            "Категория ${event.categoryId} не найдена при индексации товара ${event.id}"
        }
        val visibleIds = CategoryVisibility().visible(allCategories).map { it.id }.toSet()

        index.save(
            ProductDocument(
                id = event.id.toString(),
                sellerId = event.sellerId.toString(),
                categoryId = event.categoryId.toString(),
                categorySlug = category.slug,
                categoryActive = event.categoryId in visibleIds,
                status = event.status.name,
                title = event.title,
                description = event.description,
                price = event.price,
                stock = event.stock,
                ratingAvg = event.ratingAvg,
                reviewsCount = event.reviewsCount,
                createdAt = event.createdAt,
            )
        )
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    fun onProductDeleted(event: ProductIndexEvent.Deleted) {
        index.deleteById(event.productId)
    }
}
