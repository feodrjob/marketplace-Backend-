package catalog.web.controller

import catalog.domain.service.PublicCatalogService
import catalog.exception.InvalidCatalogQueryException
import catalog.web.dto.ProductPageResponse
import catalog.web.dto.error.ProblemResponse
import catalog.web.mapper.ProductDtoMapper
import catalog.web.mapper.ProductQueryMapper
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.Parameters
import io.swagger.v3.oas.annotations.enums.ParameterIn
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** Публичный поиск продавцов и витрина конкретного продавца (MAR-104). */
@Tag(name = "Sellers", description = "Публичные страницы и поиск продавцов")
@RestController
@RequestMapping("/api/v1/catalog/sellers", produces = ["application/json"])
class PublicSellerController(
    private val catalogService: PublicCatalogService,
    private val productMapper: ProductDtoMapper,
    private val productQueryMapper: ProductQueryMapper,
) {
    @GetMapping
    @Operation(
        operationId = "listCatalogSellers",
        summary = "Найти публичных продавцов по названию магазина",
        description = "Возвращает активных продавцов по подстроке companyName без раскрытия email.",
    )
    @Parameters(
        Parameter(name = "q", `in` = ParameterIn.QUERY, description = "Поиск по названию магазина", schema = Schema(type = "string")),
        Parameter(name = "page", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0")),
        Parameter(name = "size", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", format = "int32", minimum = "1", maximum = "100", defaultValue = "20")),
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Страница продавцов", content = [Content(mediaType = "application/json", schema = Schema(implementation = PublicSellerPageResponse::class))]),
        ApiResponse(responseCode = "400", description = "Некорректные параметры запроса", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "503", description = "Auth временно недоступен", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    )
    fun listSellers(@Parameter(hidden = true) @RequestParam parameters: MultiValueMap<String, String>): PublicSellerPageResponse {
        val parsed = parseSellerDirectoryParams(parameters)
        val result = catalogService.listSellers(parsed.query, parsed.page, parsed.size)
        return PublicSellerPageResponse(
            items = result.items.map { PublicSellerResponse(it.sellerId, it.companyName, it.description) },
            page = result.page,
            size = result.size,
            total = result.total,
        )
    }

    @GetMapping("/{sellerId}")
    @Operation(
        operationId = "getCatalogSeller",
        summary = "Получить публичные данные магазина продавца",
        description = "Возвращает название и описание магазина продавца по sellerId.",
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Профиль магазина", content = [Content(mediaType = "application/json", schema = Schema(implementation = PublicSellerResponse::class))]),
        ApiResponse(responseCode = "400", description = "Некорректный UUID продавца", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "404", description = "Продавец не найден", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "503", description = "Auth временно недоступен", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    )
    fun getSeller(
        @Parameter(description = "UUID аккаунта продавца", required = true, schema = Schema(type = "string", format = "uuid"))
        @PathVariable sellerId: UUID,
    ): PublicSellerResponse {
        val shop = catalogService.getSeller(sellerId)
        return PublicSellerResponse(shop.sellerId, shop.companyName, shop.description)
    }

    @GetMapping("/{sellerId}/products")
    @Operation(
        operationId = "listSellerCatalogProducts",
        summary = "Получить товары конкретного продавца с фильтрацией и сортировкой",
        description = "Возвращает ACTIVE товары указанного продавца в активной ветке категорий с поддержкой поиска, фильтров по цене/категориям и сортировки.",
    )
    @Parameters(
        Parameter(name = "q", `in` = ParameterIn.QUERY, description = "Поиск по названию и описанию", schema = Schema(type = "string")),
        Parameter(name = "f[price]", `in` = ParameterIn.QUERY, description = "Диапазон цен min,max", schema = Schema(type = "string")),
        Parameter(name = "f[category]", `in` = ParameterIn.QUERY, description = "Slug категорий через запятую", schema = Schema(type = "string")),
        Parameter(name = "f[categoryId]", `in` = ParameterIn.QUERY, description = "UUID категорий через запятую", schema = Schema(type = "string")),
        Parameter(name = "f[category]!", `in` = ParameterIn.QUERY, description = "Исключить категории по slug", schema = Schema(type = "string")),
        Parameter(name = "f[categoryId]!", `in` = ParameterIn.QUERY, description = "Исключить категории по UUID", schema = Schema(type = "string")),
        Parameter(name = "sort", `in` = ParameterIn.QUERY, schema = Schema(type = "string", allowableValues = ["price,asc", "price,desc", "createdAt,asc", "createdAt,desc", "rating,asc", "rating,desc"])),
        Parameter(name = "page", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0")),
        Parameter(name = "size", `in` = ParameterIn.QUERY, schema = Schema(type = "integer", format = "int32", minimum = "1", maximum = "100", defaultValue = "20")),
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Страница товаров продавца", content = [Content(mediaType = "application/json", schema = Schema(implementation = ProductPageResponse::class))]),
        ApiResponse(responseCode = "400", description = "Некорректные параметры запроса или UUID", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "404", description = "Продавец не найден", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
        ApiResponse(responseCode = "503", description = "PostgreSQL, Elasticsearch или Auth временно недоступны", content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))]),
    )
    fun listSellerProducts(
        @Parameter(description = "UUID аккаунта продавца", required = true, schema = Schema(type = "string", format = "uuid"))
        @PathVariable sellerId: UUID,
        @Parameter(hidden = true) @RequestParam parameters: MultiValueMap<String, String>,
    ): ProductPageResponse {
        val query = productQueryMapper.toQuery(parameters)
        if (query.sellerIds.isNotEmpty() || query.excludedSellerIds.isNotEmpty()) {
            throw InvalidCatalogQueryException("Seller filter cannot be combined with seller storefront path")
        }
        return productMapper.toResponse(catalogService.listSellerProducts(sellerId, query))
    }
}

@Schema(description = "Публичные данные магазина продавца", requiredProperties = ["sellerId", "companyName", "description"])
data class PublicSellerResponse(
    @field:Schema(description = "UUID аккаунта продавца")
    val sellerId: UUID,
    @field:Schema(description = "Название магазина")
    val companyName: String,
    @field:Schema(description = "Описание магазина или null", types = ["string", "null"])
    val description: String?,
)

@Schema(description = "Страница публичных продавцов", requiredProperties = ["items", "page", "size", "total"])
data class PublicSellerPageResponse(
    val items: List<PublicSellerResponse>,
    val page: Int,
    val size: Int,
    val total: Long,
)
