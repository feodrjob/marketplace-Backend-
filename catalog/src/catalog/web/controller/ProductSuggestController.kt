package catalog.web.controller

import catalog.domain.model.ProductListingQuery
import catalog.domain.service.PublicCatalogService
import catalog.exception.InvalidCatalogQueryException
import catalog.infrastructure.media.CatalogMediaEnricher
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Поисковые подсказки (MAR-105):
 * - queries: короткие осмысленные фразы (1-3 слова вокруг совпадения, а не длинные названия товаров),
 * - products: товары с реальными thumbnailUrl (thumb / poster через Media Service).
 */
@Tag(name = "Products", description = "Публичный поиск, подсказки и карточки товаров")
@RestController
@RequestMapping("/api/v1/catalog/products", produces = [MediaType.APPLICATION_JSON_VALUE])
class ProductSuggestController(
    private val catalogService: PublicCatalogService,
    private val mediaEnricher: CatalogMediaEnricher,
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
        val firstMediaByProduct = page.items.mapNotNull { item ->
            item.images.minByOrNull { it.sortOrder }?.mediaId?.let { item.id to it }
        }.toMap()
        val infoById = mediaEnricher.lookup(firstMediaByProduct.values)

        val products = page.items.map { item ->
            val mediaInfo = firstMediaByProduct[item.id]?.let { infoById[it] }
            ProductSuggestItem(
                id = item.id,
                title = item.title,
                categoryId = item.categoryId,
                categoryName = item.categoryName,
                categorySlug = item.categorySlug,
                price = item.price,
                thumbnailUrl = mediaEnricher.thumbnailUrl(mediaInfo),
            )
        }
        val queries = buildShortQuerySuggestions(trimmed, page.items.map { it.title }, page.items.map { it.categoryName }, size)
        return ProductSuggestResponse(queries = queries, products = products)
    }

    private fun buildShortQuerySuggestions(
        rawQuery: String,
        titles: List<String>,
        categories: List<String>,
        limit: Int,
    ): List<String> {
        val needle = rawQuery.lowercase()
        val seen = linkedSetOf<String>()

        for (title in titles) {
            val words = title
                .replace(PUNCT_REGEX, " ")
                .trim()
                .split(WS_REGEX)
                .filter { it.length >= 2 }
            val matchIdx = words.indexOfFirst { it.lowercase().startsWith(needle) }
                .takeIf { it >= 0 }
                ?: words.indexOfFirst { it.lowercase().contains(needle) }

            if (matchIdx >= 0) {
                // Короткое дополнение: само слово + при наличии 1 следующее слово (или предыдущее).
                val wordOnly = words[matchIdx].lowercase()
                seen.add(wordOnly)
                if (matchIdx + 1 < words.size) {
                    seen.add("${words[matchIdx]} ${words[matchIdx + 1]}".lowercase())
                }
                if (matchIdx > 0) {
                    seen.add("${words[matchIdx - 1]} ${words[matchIdx]}".lowercase())
                }
            }
            if (seen.size >= limit) break
        }
        if (seen.size < limit) {
            for (cat in categories) {
                val c = cat.trim().lowercase()
                if (c.isNotEmpty()) seen.add(c)
                if (seen.size >= limit) break
            }
        }
        return seen.take(limit)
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

    private companion object {
        val PUNCT_REGEX = Regex("""[^\p{L}\p{N}\s-]+""")
        val WS_REGEX = Regex("""\s+""")
    }
}
