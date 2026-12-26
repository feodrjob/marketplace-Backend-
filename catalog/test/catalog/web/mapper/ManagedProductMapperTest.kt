package catalog.web.mapper

import catalog.common.enums.ProductStatus
import catalog.domain.model.CategoryModel
import catalog.domain.model.ProductModel
import catalog.domain.model.SellerShop
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemorySellerShopLookup
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ManagedProductMapperTest {
    @Test
    @DisplayName("Страница кабинета собирается из списка и из среза")
    fun mapsPagesWithAndWithoutEnricher() {
        val categories = InMemoryCategoryRepository()
        val sellers = InMemorySellerShopLookup()
        val categoryId = UUID.fromString("00000000-0000-0000-0000-000000000001")
        val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")
        categories.save(CategoryModel(categoryId, null, "Books", "books", 0, true))
        sellers.save(SellerShop(sellerId, "Shop", "desc"))
        val mapper = ManagedProductMapper(categories, sellers, null)
        val product = ProductModel(
            UUID.randomUUID(), sellerId, categoryId, "Book", "text", 10, ProductStatus.ACTIVE, 2, emptyList(),
            Instant.parse("2026-12-26T00:00:00Z"), Instant.parse("2026-12-26T00:00:00Z"),
        )
        assertEquals("Books", mapper.response(product).categoryName)
        assertEquals("Shop", mapper.page(listOf(product), ManagedPageQuery(0, 10, emptyList())).items.single().companyName)
        assertEquals(0, mapper.page(emptyList(), ManagedPageQuery(1, 1, emptyList())).items.size)
        val slice = catalog.domain.repository.ManagedProductSlice(listOf(product), 1)
        assertEquals(1, mapper.page(slice, ManagedPageQuery(0, 10, emptyList())).total)
        assertEquals(0, mapper.page(catalog.domain.repository.ManagedProductSlice(emptyList(), 0), ManagedPageQuery(0, 10, emptyList())).items.size)
    }
}
