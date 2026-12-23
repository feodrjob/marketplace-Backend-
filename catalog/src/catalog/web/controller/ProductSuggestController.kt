package catalog.web.controller

import catalog.domain.model.ProductListingQuery
import catalog.domain.service.PublicCatalogService
import catalog.exception.InvalidCatalogQueryException
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** Лёгкий эндпоинт поисковых подсказок (MAR-105) поверх Elasticsearch prefix + fuzzy поиска. */
@Tag(name = "Products", description = "Публичный поиск, подсказки и карточки товаров")
@RestController
@RequestMapping("/api/v1/catalog/products", produces = [MediaType.APPLICATION_JSON_VALUE])
class ProductSuggestController(
    private val catalogService: PublicCatalogService,
) {
    @GetMapping("/suggest")
    @Operation(operationId = "suggestCatalogProducts", summary = "Подсказки при вводе поискового запроса (MAR-105)")
    fun suggest(
        @RequestParam(name = "q", defaultValue = "") q: String,
        @RequestParam(name = "size", defaultValue = "5") size: Int,
    ): ProductSuggestResponse {
        if (size !in 1..10) {
            throw InvalidCatalogQueryException("size must be between 1 and 10")
        }
        val trimmed = q.trim()
        if (trimmed.isEmpty()) {
            return ProductSuggestResponse(queries = emptyList(), products = emptyList())
        }
        val query = ProductListingQuery.parse(
            text = trimmed.take(100),
            filters = emptyList(),
            sort = null,
            page = "0",
            size = size.toString(),
        )
        val page = catalogService.listProducts(query)
        val products = page.items.map { item ->
            ProductSuggestItem(
                id = item.id,
                title = item.title,
                categoryId = item.categoryId,
                categoryName = item.categoryName,
                categorySlug = item.categorySlug,
                price = item.price,
                thumbnailUrl = null,
            )
        }
        val queries = products.map { it.title }.distinct().take(size)
        return ProductSuggestResponse(queries = queries, products = products)
    }

    data class ProductSuggestItem(
        val id: UUID,
        val title: String,
        val categoryId: UUID,
        val categoryName: String,
        val categorySlug: String,
        val price: Long,
        val thumbnailUrl: String?,
    )

    data class ProductSuggestResponse(
        val queries: List<String>,
        val products: List<ProductSuggestItem>,
    )
}
