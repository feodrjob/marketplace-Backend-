package catalog.web.controller

import catalog.domain.model.CatalogActor
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.ProductNotFoundException
import catalog.infrastructure.media.CatalogMediaEnricher
import catalog.web.dto.ProductImageResponse
import catalog.web.dto.ProductMediaItem
import catalog.web.security.principalAccountId
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import java.time.Instant
import java.util.UUID

/** Избранные товары покупателя и счётчик favoritesCount для продавцов (MAR-106). */
@Tag(name = "Favorites", description = "Избранные товары покупателя (MAR-106)")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/favorites", produces = [MediaType.APPLICATION_JSON_VALUE])
class FavoritesController(
    private val jdbc: JdbcTemplate,
    private val mediaEnricher: CatalogMediaEnricher,
) {
    @GetMapping
    @Operation(operationId = "listFavorites", summary = "Список избранных товаров текущего пользователя")
    fun list(
        @AuthenticationPrincipal principal: Any,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): FavoriteProductPageResponse {
        val userId = requireNotNull(principalAccountId(principal)) { "Authenticated user required" }
        if (page < 0 || size !in 1..100) {
            throw InvalidCatalogQueryException("Invalid page or size")
        }
        val total = jdbc.queryForObject(
            "SELECT count(*) FROM catalog.favorites f JOIN catalog.products p ON p.id = f.product_id WHERE f.user_id = ?",
            Long::class.java,
            userId,
        ) ?: 0L
        val items = jdbc.query(
            """
            SELECT p.id, p.title, p.description, p.price, p.stock, p.category_id, c.name AS category_name, c.slug AS category_slug,
                   p.seller_id, p.status, p.rating_avg, p.reviews_count, p.created_at, p.updated_at
            FROM catalog.favorites f
            JOIN catalog.products p ON p.id = f.product_id
            JOIN catalog.categories c ON c.id = p.category_id
            WHERE f.user_id = ?
            ORDER BY f.created_at DESC, p.id ASC
            LIMIT ? OFFSET ?
            """.trimIndent(),
            { rs, _ ->
                FavoriteProductItem(
                    id = rs.getObject("id", UUID::class.java),
                    title = rs.getString("title"),
                    description = rs.getString("description"),
                    price = rs.getLong("price"),
                    stock = rs.getInt("stock"),
                    categoryId = rs.getObject("category_id", UUID::class.java),
                    categoryName = rs.getString("category_name"),
                    categorySlug = rs.getString("category_slug"),
                    sellerId = rs.getObject("seller_id", UUID::class.java),
                    status = rs.getString("status"),
                    ratingAvg = rs.getDouble("rating_avg"),
                    reviewsCount = rs.getInt("reviews_count"),
                    isFavorite = true,
                    createdAt = rs.getTimestamp("created_at").toInstant(),
                    updatedAt = rs.getTimestamp("updated_at").toInstant(),
                )
            },
            userId,
            size,
            page.toLong() * size,
        )
        val withMedia = if (items.isEmpty()) items else {
            val productIds = items.map { it.id }
            val placeholders = productIds.joinToString(",") { "?" }
            val mediaByProduct = mutableMapOf<UUID, MutableList<Pair<UUID, Int>>>()
            val allMediaIds = mutableListOf<UUID>()
            jdbc.query(
                "SELECT product_id, media_id, sort_order FROM catalog.product_images WHERE product_id IN ($placeholders) ORDER BY sort_order ASC",
                { rs ->
                    val pid = rs.getObject("product_id", UUID::class.java)
                    val mid = rs.getObject("media_id", UUID::class.java)
                    allMediaIds.add(mid)
                    mediaByProduct.computeIfAbsent(pid) { mutableListOf() }.add(mid to rs.getInt("sort_order"))
                },
                *productIds.toTypedArray(),
            )
            val infoById = mediaEnricher.lookup(allMediaIds)
            items.map { item ->
                val media = mediaByProduct[item.id].orEmpty().map { (mid, order) ->
                    mediaEnricher.toMediaItem(mid, order, infoById[mid])
                }
                item.copy(media = media, images = media.map { ProductImageResponse(it.mediaId, it.sortOrder) })
            }
        }
        return FavoriteProductPageResponse(items = withMedia, page = page, size = size, total = total)
    }

    @GetMapping("/ids")
    @Operation(operationId = "listFavoriteIds", summary = "Список UUID всех избранных товаров")
    fun ids(@AuthenticationPrincipal principal: Any): FavoriteIdsResponse {
        val userId = requireNotNull(principalAccountId(principal)) { "Authenticated user required" }
        val ids = jdbc.query(
            "SELECT product_id FROM catalog.favorites WHERE user_id = ? ORDER BY created_at DESC",
            { rs, _ -> rs.getObject("product_id", UUID::class.java) },
            userId,
        )
        return FavoriteIdsResponse(ids)
    }

    @PutMapping("/{id}")
    @Transactional
    @Operation(operationId = "addFavorite", summary = "Добавить товар в избранное (идемпотентно)")
    fun add(@AuthenticationPrincipal principal: Any, @PathVariable id: UUID): ResponseEntity<Void> {
        val userId = requireNotNull(principalAccountId(principal)) { "Authenticated user required" }
        val exists = (jdbc.queryForObject("SELECT count(*) FROM catalog.products WHERE id = ?", Long::class.java, id) ?: 0L) > 0L
        if (!exists) throw ProductNotFoundException()
        val inserted = jdbc.update(
            "INSERT INTO catalog.favorites(user_id, product_id) VALUES (?, ?) ON CONFLICT (user_id, product_id) DO NOTHING",
            userId,
            id,
        )
        if (inserted > 0) {
            jdbc.update("UPDATE catalog.products SET favorites_count = favorites_count + 1 WHERE id = ?", id)
        }
        return ResponseEntity.noContent().build()
    }

    @DeleteMapping("/{id}")
    @Transactional
    @Operation(operationId = "removeFavorite", summary = "Удалить товар из избранного (идемпотентно)")
    fun remove(@AuthenticationPrincipal principal: Any, @PathVariable id: UUID): ResponseEntity<Void> {
        val userId = requireNotNull(principalAccountId(principal)) { "Authenticated user required" }
        val deleted = jdbc.update(
            "DELETE FROM catalog.favorites WHERE user_id = ? AND product_id = ?",
            userId,
            id,
        )
        if (deleted > 0) {
            jdbc.update("UPDATE catalog.products SET favorites_count = GREATEST(0, favorites_count - 1) WHERE id = ?", id)
        }
        return ResponseEntity.noContent().build()
    }

    data class FavoriteIdsResponse(val productIds: List<UUID>)
    data class FavoriteProductItem(
        val id: UUID,
        val title: String,
        val description: String?,
        val price: Long,
        val stock: Int,
        val categoryId: UUID,
        val categoryName: String,
        val categorySlug: String,
        val sellerId: UUID,
        val status: String,
        val ratingAvg: Double,
        val reviewsCount: Int,
        val isFavorite: Boolean,
        val createdAt: Instant,
        val updatedAt: Instant,
        val images: List<ProductImageResponse> = emptyList(),
        val media: List<ProductMediaItem> = emptyList(),
    )
    data class FavoriteProductPageResponse(
        val items: List<FavoriteProductItem>,
        val page: Int,
        val size: Int,
        val total: Long,
    )
}
