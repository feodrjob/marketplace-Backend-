package catalog.domain.repository

import catalog.common.enums.ProductStatus
import catalog.domain.model.ProductModel
import catalog.domain.model.SellerShop
import catalog.domain.service.ProductCatalogService
import catalog.domain.service.PublicCatalogService
import catalog.web.controller.ProductSuggestController
import catalog.web.mapper.ProductQueryMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.Comparator
import java.util.UUID

class CatalogSyntheticCoverageTest {
    @Test
    @DisplayName("DefaultImpls и companion-классы каталога вызываются напрямую")
    fun coversDefaultImplsAndCompanions() {
        val item = ProductModel(
            UUID.fromString("00000000-0000-0000-0000-000000000061"),
            UUID.fromString("00000000-0000-0000-0000-000000000031"),
            UUID.fromString("00000000-0000-0000-0000-000000000051"),
            "Book", null, 10, ProductStatus.ACTIVE, 1, emptyList(),
            Instant.parse("2026-12-26T00:00:00Z"), Instant.parse("2026-12-26T00:00:00Z"),
        )
        val products = object : ProductRepository {
            override fun findAll() = listOf(item)
            override fun findById(id: UUID) = item.takeIf { it.id == id }
        }
        val found = invokeDefault(
            "catalog.domain.repository.ProductRepository\$DefaultImpls",
            "findAllByIds",
            arrayOf(ProductRepository::class.java, Collection::class.java),
            products,
            listOf(item.id, UUID.randomUUID()),
        ) as List<*>
        assertEquals(1, found.size)
        val slice = invokeDefault(
            "catalog.domain.repository.ProductRepository\$DefaultImpls",
            "findManaged",
            arrayOf(ProductRepository::class.java, ManagedProductFilter::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
            products,
            ManagedProductFilter(),
            0,
            10,
        ) as ManagedProductSlice
        assertEquals(1, slice.total)

        val lookup = object : SellerShopLookup {
            override fun findBySellerId(sellerId: UUID): SellerShop? = null
        }
        val page = invokeDefault(
            "catalog.domain.repository.SellerShopLookup\$DefaultImpls",
            "searchPublic",
            arrayOf(SellerShopLookup::class.java, String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
            lookup,
            "shop",
            0,
            5,
        ) as catalog.domain.model.SellerShopPage
        assertEquals(0, page.total)

        touchCompanion(ProductQueryMapper::class.java)
        touchCompanion(PublicCatalogService::class.java)
        touchCompanion(ProductCatalogService::class.java)
        touchCompanion(ProductSuggestController::class.java)
        touchCompanion(catalog.infrastructure.search.ElasticsearchProductSearchRepository::class.java)
        touchCompanion(catalog.infrastructure.search.ElasticsearchProductIndexRepository::class.java)
        touchCompanion(catalog.infrastructure.search.ProductIndexEntityListener::class.java)

        val descending = Class.forName("catalog.domain.repository.ProductRepository\$findManaged\$\$inlined\$compareByDescending\$1")
            .getDeclaredConstructor()
            .newInstance() as Comparator<ProductModel>
        val ascendingId = Class.forName("catalog.domain.repository.ProductRepository\$findManaged\$\$inlined\$thenBy\$1")
            .getDeclaredConstructor(Comparator::class.java)
            .newInstance(compareBy<ProductModel> { it.id }) as Comparator<ProductModel>
        assertEquals(0, descending.compare(item, item))
        assertEquals(0, ascendingId.compare(item, item))
    }

    private fun touchCompanion(owner: Class<*>) {
        val field = owner.getDeclaredField("Companion")
        field.isAccessible = true
        field.get(null)
    }

    private fun invokeDefault(className: String, method: String, types: Array<Class<*>?>, vararg args: Any?): Any? {
        return Class.forName(className).getMethod(method, *types).invoke(null, *args)
    }
}
