package catalog.domain.service

import catalog.common.enums.ProductStatus
import catalog.domain.model.CategoryModel
import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductModel
import catalog.domain.model.SellerShop
import catalog.domain.repository.SellerShopLookup
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemoryProductRepository
import catalog.domain.support.InMemorySellerShopLookup
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class InternalProductValidationServiceTest {
    private lateinit var products: InMemoryProductRepository
    private lateinit var categories: InMemoryCategoryRepository
    private lateinit var shops: InMemorySellerShopLookup

    private val activeCategoryId = UUID.randomUUID()
    private val inactiveCategoryId = UUID.randomUUID()
    private val sellerId = UUID.randomUUID()
    private val now = Instant.parse("2026-12-01T00:00:00Z")

    @BeforeEach
    fun setUp() {
        products = InMemoryProductRepository()
        categories = InMemoryCategoryRepository()
        shops = InMemorySellerShopLookup()

        categories.save(CategoryModel(activeCategoryId, null, "Книги", "books", 0, true))
        categories.save(CategoryModel(inactiveCategoryId, null, "Скрытая", "hidden-cat", 1, false))
        shops.save(SellerShop(sellerId, "Книжный дом", null))
    }

    @Test
    fun validatesStatusesCategoryVisibilityImagesAndDeduplicates() {
        val activeId = UUID.randomUUID()
        val hiddenId = UUID.randomUUID()
        val inactiveCatProductId = UUID.randomUUID()
        val missingId = UUID.randomUUID()
        val firstMedia = UUID.randomUUID()
        val secondMedia = UUID.randomUUID()

        products.save(
            ProductModel(
                id = activeId,
                sellerId = sellerId,
                categoryId = activeCategoryId,
                title = "Книга",
                description = null,
                price = 500,
                status = ProductStatus.ACTIVE,
                stock = 10,
                images = listOf(
                    ProductImageRef(activeId, secondMedia, 2),
                    ProductImageRef(activeId, firstMedia, 0),
                ),
                createdAt = now,
                updatedAt = now,
            ),
        )
        products.save(
            ProductModel(
                id = hiddenId,
                sellerId = sellerId,
                categoryId = activeCategoryId,
                title = "Скрытая книга",
                description = null,
                price = 250,
                status = ProductStatus.HIDDEN,
                images = emptyList(),
                createdAt = now,
                updatedAt = now,
            ),
        )
        products.save(
            ProductModel(
                id = inactiveCatProductId,
                sellerId = sellerId,
                categoryId = inactiveCategoryId,
                title = "В неактивной категории",
                description = null,
                price = 300,
                status = ProductStatus.ACTIVE,
                images = emptyList(),
                createdAt = now,
                updatedAt = now,
            ),
        )

        val shopCalls = AtomicInteger(0)
        val countingShops = object : SellerShopLookup {
            override fun findBySellerId(sellerId: UUID): SellerShop? {
                shopCalls.incrementAndGet()
                return shops.findBySellerId(sellerId)
            }
        }
        val service = InternalProductValidationService(products, categories, countingShops)

        val result = service.validateBatch(listOf(activeId, missingId, hiddenId, activeId, inactiveCatProductId))

        assertEquals(3, result.size)
        assertEquals(1, shopCalls.get())

        val first = result[0]
        assertEquals(activeId, first.productId)
        assertEquals(sellerId, first.sellerId)
        assertEquals("Книжный дом", first.companyName)
        assertEquals("Книга", first.title)
        assertEquals(500L, first.price)
        assertEquals(ProductStatus.ACTIVE, first.status)
        assertEquals(10, first.stock)
        assertTrue(first.available)
        assertEquals(firstMedia, first.imageMediaId)

        val second = result[1]
        assertEquals(hiddenId, second.productId)
        assertEquals(ProductStatus.HIDDEN, second.status)
        assertFalse(second.available)
        assertNull(second.imageMediaId)

        val third = result[2]
        assertEquals(inactiveCatProductId, third.productId)
        assertEquals(ProductStatus.ACTIVE, third.status)
        assertFalse(third.available)
    }

    @Test
    fun returnsEmptyWithoutCallingShopsWhenInputIsEmptyOrMissing() {
        val shopCalls = AtomicInteger(0)
        val countingShops = object : SellerShopLookup {
            override fun findBySellerId(sellerId: UUID): SellerShop? {
                shopCalls.incrementAndGet()
                return null
            }
        }
        val service = InternalProductValidationService(products, categories, countingShops)

        assertTrue(service.validateBatch(emptyList()).isEmpty())
        assertTrue(service.validateBatch(listOf(UUID.randomUUID())).isEmpty())
        assertEquals(0, shopCalls.get())
    }
}
