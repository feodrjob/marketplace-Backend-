package catalog.infrastructure.search

import catalog.common.enums.ProductStatus
import catalog.domain.model.CategoryModel
import catalog.domain.repository.CategoryRepository
import catalog.infrastructure.persistence.entity.ProductEntity
import catalog.infrastructure.persistence.repository.ProductRepository
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.time.Instant
import java.util.UUID

class ProductIndexInitializerTest {

    private val products: ProductRepository = mock(ProductRepository::class.java)
    private val categories: CategoryRepository = mock(CategoryRepository::class.java)
    private val index: ElasticsearchProductIndexRepository = mock(ElasticsearchProductIndexRepository::class.java)
    private val initializer = ProductIndexInitializer(products, categories, index)

    @Test
    fun `initialize indexes all pages without per-batch refresh and refreshes once at the end`() {
        val categoryId = UUID.randomUUID()
        val sellerId = UUID.randomUUID()
        val now = Instant.parse("2026-12-15T00:00:00Z")
        `when`(categories.findAll()).thenReturn(
            listOf(CategoryModel(categoryId, null, "Books", "books", 1, true)),
        )

        val p1 = ProductEntity(
            id = UUID.randomUUID(),
            sellerId = sellerId,
            categoryId = categoryId,
            title = "Книга 1",
            description = null,
            price = 100L,
            status = ProductStatus.ACTIVE,
        ).apply { createdAt = now }
        val p2 = ProductEntity(
            id = UUID.randomUUID(),
            sellerId = sellerId,
            categoryId = categoryId,
            title = "Книга 2",
            description = null,
            price = 200L,
            status = ProductStatus.ACTIVE,
        ).apply { createdAt = now }

        val page0 = PageImpl(listOf(p1), PageRequest.of(0, 500), 501L)
        val page1 = PageImpl(listOf(p2), PageRequest.of(1, 500), 501L)
        `when`(products.findAll(PageRequest.of(0, 500))).thenReturn(page0)
        `when`(products.findAll(PageRequest.of(1, 500))).thenReturn(page1)

        initializer.initialize()

        val expectedDoc1 = ProductDocument(
            id = p1.id.toString(),
            sellerId = sellerId.toString(),
            categoryId = categoryId.toString(),
            categorySlug = "books",
            categoryActive = true,
            status = "ACTIVE",
            title = "Книга 1",
            description = null,
            price = 100L,
            createdAt = now,
        )
        val expectedDoc2 = ProductDocument(
            id = p2.id.toString(),
            sellerId = sellerId.toString(),
            categoryId = categoryId.toString(),
            categorySlug = "books",
            categoryActive = true,
            status = "ACTIVE",
            title = "Книга 2",
            description = null,
            price = 200L,
            createdAt = now,
        )

        val order = inOrder(index)
        order.verify(index).ensureIndexExists()
        order.verify(index).saveAll(listOf(expectedDoc1), false)
        order.verify(index).saveAll(listOf(expectedDoc2), false)
        order.verify(index).refresh()

        verify(index, never()).saveAll(anyList(), eq(true))
        verify(index, times(1)).refresh()
    }
}
