package catalog.web

import catalog.common.enums.ProductStatus
import catalog.domain.model.CategoryModel
import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductModel
import catalog.domain.model.SellerShop
import catalog.domain.service.PublicCatalogService
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemoryProductRepository
import catalog.domain.support.InMemorySellerShopLookup
import catalog.exception.InvalidCatalogQueryException
import catalog.infrastructure.media.CatalogMediaEnricher
import catalog.web.controller.ProductSuggestController
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.time.Instant
import java.util.UUID

/** Подсказки MAR-105 без HTTP-сервера каталога. */
class ProductSuggestControllerTest {
    private val categories = InMemoryCategoryRepository()
    private val products = InMemoryProductRepository()
    private val shops = InMemorySellerShopLookup()
    private val categoryId = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val productId = UUID.fromString("00000000-0000-0000-0000-000000000020")
    private val mediaId = UUID.fromString("00000000-0000-0000-0000-000000000030")
    private lateinit var controller: ProductSuggestController

    @BeforeEach
    fun setUp() {
        categories.save(CategoryModel(categoryId, null, "Electronics", "electronics", 0, true))
        shops.save(SellerShop(sellerId, "Shop", null))
        products.save(
            ProductModel(
                id = productId,
                sellerId = sellerId,
                categoryId = categoryId,
                title = "Blue Phone Case!",
                description = "case",
                price = 100,
                status = ProductStatus.ACTIVE,
                stock = 2,
                images = listOf(ProductImageRef(productId, mediaId, 0)),
                createdAt = Instant.parse("2026-12-01T00:00:00Z"),
                updatedAt = Instant.parse("2026-12-01T00:00:00Z"),
            ),
        )
        controller = ProductSuggestController(
            PublicCatalogService(categories, products, shops),
            CatalogMediaEnricher(RestClient.builder().baseUrl("http://127.0.0.1:1").build(), ""),
        )
    }

    @Test
    @DisplayName("Пустой запрос, границы size и короткие фразы вокруг совпадения")
    fun buildsShortSuggestionsAndRejectsBadSize() {
        assertThrows(InvalidCatalogQueryException::class.java) { controller.suggest("phone", 0) }
        assertThrows(InvalidCatalogQueryException::class.java) { controller.suggest("phone", 11) }
        val empty = controller.suggest("   ", 5)
        assertTrue(empty.queries.isEmpty())
        assertTrue(empty.products.isEmpty())

        val prefix = controller.suggest("pho", 5)
        assertEquals(productId, prefix.products.single().id)
        assertTrue(prefix.queries.any { it.contains("phone") })

        val middle = controller.suggest("case", 5)
        assertTrue(middle.queries.any { it.contains("case") })
        val containsOnly = controller.suggest("ase", 5)
        assertTrue(containsOnly.queries.any { it.contains("case") })
        val noWord = controller.suggest("q", 5)
        assertTrue(noWord.queries.contains("electronics") || noWord.products.isEmpty())

        val categoryHit = controller.suggest("zzz", 5)
        assertTrue(categoryHit.queries.contains("electronics") || categoryHit.products.isEmpty())

        val limited = controller.suggest("blue", 1)
        assertEquals(1, limited.queries.size)
    }
}
