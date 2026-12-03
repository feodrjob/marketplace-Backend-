package catalog.infrastructure.search

import catalog.common.enums.ProductStatus
import catalog.infrastructure.persistence.entity.CategoryEntity
import catalog.infrastructure.persistence.entity.ProductEntity
import catalog.infrastructure.persistence.repository.CategoryRepository as JpaCategoryRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import java.time.Instant
import java.util.UUID

class ProductIndexSyncListenerTest {

    private val categoryRepository: JpaCategoryRepository = mock(JpaCategoryRepository::class.java)
    private val indexRepository: ElasticsearchProductIndexRepository = mock(ElasticsearchProductIndexRepository::class.java)
    private val listener = ProductIndexSyncListener(categoryRepository, indexRepository)

    @Test
    fun `onProductSaved indexes product with categoryActive computed from parent branch`() {
        val rootId = UUID.randomUUID()
        val childId = UUID.randomUUID()
        val productId = UUID.randomUUID()
        val sellerId = UUID.randomUUID()
        val now = Instant.now()
        `when`(categoryRepository.findAll()).thenReturn(
            listOf(
                CategoryEntity(id = rootId, parentId = null, name = "Root", slug = "root", sortOrder = 0, isActive = false),
                CategoryEntity(id = childId, parentId = rootId, name = "Child", slug = "child", sortOrder = 1, isActive = true),
            )
        )

        listener.onProductSaved(
            ProductIndexEvent.Saved(
                id = productId,
                sellerId = sellerId,
                categoryId = childId,
                status = ProductStatus.ACTIVE,
                title = "Товар",
                description = "Описание",
                price = 100L,
                createdAt = now,
            )
        )

        verify(indexRepository).save(
            ProductDocument(
                id = productId.toString(),
                sellerId = sellerId.toString(),
                categoryId = childId.toString(),
                categorySlug = "child",
                categoryActive = false,
                status = "ACTIVE",
                title = "Товар",
                description = "Описание",
                price = 100L,
                createdAt = now,
            )
        )
    }

    @Test
    fun `onProductSaved marks categoryActive true when category branch is active`() {
        val catId = UUID.randomUUID()
        val productId = UUID.randomUUID()
        val sellerId = UUID.randomUUID()
        val now = Instant.now()
        `when`(categoryRepository.findAll()).thenReturn(
            listOf(
                CategoryEntity(id = catId, parentId = null, name = "Tech", slug = "tech", sortOrder = 0, isActive = true),
            )
        )

        listener.onProductSaved(
            ProductIndexEvent.Saved(
                id = productId,
                sellerId = sellerId,
                categoryId = catId,
                status = ProductStatus.HIDDEN,
                title = "Товар",
                description = null,
                price = 250L,
                createdAt = now,
            )
        )

        verify(indexRepository).save(
            ProductDocument(
                id = productId.toString(),
                sellerId = sellerId.toString(),
                categoryId = catId.toString(),
                categorySlug = "tech",
                categoryActive = true,
                status = "HIDDEN",
                title = "Товар",
                description = null,
                price = 250L,
                createdAt = now,
            )
        )
    }

    @Test
    fun `onProductDeleted deletes document from Elasticsearch`() {
        val productId = UUID.randomUUID()

        listener.onProductDeleted(ProductIndexEvent.Deleted(productId))

        verify(indexRepository).deleteById(productId)
    }

    @Test
    fun `entity listener publishes Saved and Deleted events`() {
        val published = mutableListOf<Any>()
        val entityListener = ProductIndexEntityListener()
        entityListener.setApplicationEventPublisher(ApplicationEventPublisher { published.add(it) })

        val productId = UUID.randomUUID()
        val sellerId = UUID.randomUUID()
        val categoryId = UUID.randomUUID()
        val now = Instant.now()
        val entity = ProductEntity(
            id = productId,
            sellerId = sellerId,
            categoryId = categoryId,
            title = "Ноутбук",
            description = "Описание",
            price = 50000L,
            status = ProductStatus.ACTIVE,
        ).apply { createdAt = now }

        entityListener.onSaved(entity)
        entityListener.onDeleted(entity)

        assertEquals(2, published.size)
        assertEquals(
            ProductIndexEvent.Saved(
                id = productId,
                sellerId = sellerId,
                categoryId = categoryId,
                status = ProductStatus.ACTIVE,
                title = "Ноутбук",
                description = "Описание",
                price = 50000L,
                createdAt = now,
            ),
            published[0],
        )
        assertEquals(ProductIndexEvent.Deleted(productId), published[1])
    }
}
