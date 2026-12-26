package catalog.web.mapper

import catalog.exception.InvalidCatalogQueryException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.util.LinkedMultiValueMap

class ProductQueryMapperCoverageTest {
    private val mapper = ProductQueryMapper()

    @Test
    @DisplayName("Запрос витрины отвергает повтор, неизвестное поле и слишком глубокую страницу")
    fun rejectsInvalidQueryShapes() {
        val duplicated = LinkedMultiValueMap<String, String>()
        duplicated.add("q", "a")
        duplicated.add("q", "b")
        assertThrows(InvalidCatalogQueryException::class.java) { mapper.toQuery(duplicated) }

        val unknown = LinkedMultiValueMap<String, String>()
        unknown.add("extra", "1")
        assertThrows(InvalidCatalogQueryException::class.java) { mapper.toQuery(unknown) }

        val huge = LinkedMultiValueMap<String, String>()
        huge.add("size", "101")
        assertThrows(InvalidCatalogQueryException::class.java) { mapper.toQuery(huge) }

        val deep = LinkedMultiValueMap<String, String>()
        deep.add("page", "200")
        deep.add("size", "100")
        assertThrows(InvalidCatalogQueryException::class.java) { mapper.toQuery(deep) }

        val filters = LinkedMultiValueMap<String, String>()
        filters.add("q", "phone")
        filters.add("f[category]", "books")
        filters.add("f[sellerId]!", "00000000-0000-0000-0000-000000000010")
        val query = mapper.toQuery(filters)
        assertEquals("phone", query.text)
        assertEquals(1, query.categorySlugs.size)
        assertEquals(1, query.excludedSellerIds.size)

        val full = LinkedMultiValueMap<String, String>()
        full.add("q", "book")
        full.add("sort", "price,asc")
        full.add("page", "1")
        full.add("size", "10")
        full.add("f[price]", "1,20")
        full.add("f[categoryId]", "00000000-0000-0000-0000-000000000001")
        full.add("f[category]!", "auto")
        full.add("f[categoryId]!", "00000000-0000-0000-0000-000000000002")
        full.add("f[sellerId]", "00000000-0000-0000-0000-000000000010")
        val parsed = mapper.toQuery(full)
        assertEquals("book", parsed.text)
        assertEquals(1, parsed.page)
        assertEquals(10, parsed.size)
        assertEquals(1L, parsed.priceMin)
        assertEquals(20L, parsed.priceMax)
    }
}
