package catalog.web.controller

import catalog.common.enums.ProductStatus
import catalog.domain.model.CatalogActor
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.ProductNotFoundException
import catalog.infrastructure.auth.AuthRestrictionsClient
import catalog.infrastructure.media.CatalogMediaEnricher
import catalog.infrastructure.search.ProductIndexEvent
import catalog.web.dto.ProductMediaItem
import catalog.web.dto.error.ProblemResponse
import catalog.web.security.principalAccountId
import catalog.web.security.principalIsAdmin
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import java.time.Instant
import java.util.UUID

/** Отзывы и рейтинг товаров (MAR-100 max): markdown, вложения, ограничение REVIEWS из Auth. */
@Tag(name = "Reviews", description = "Отзывы и рейтинг товаров (MAR-100 max)")
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ReviewsController(
    private val jdbc: JdbcTemplate,
    private val authRestrictions: AuthRestrictionsClient,
    private val mediaEnricher: CatalogMediaEnricher,
    private val events: ApplicationEventPublisher,
) {
    @GetMapping("/catalog/products/{id}/reviews")
    @Operation(operationId = "listProductReviews", summary = "Список отзывов к товару")
    fun listByProduct(
        @PathVariable id: UUID,
        @RequestParam(defaultValue = "createdAt,desc") sort: String,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @AuthenticationPrincipal principal: Any?,
    ): ReviewPageResponse {
        val currentUserId = principalAccountId(principal)
        if (page < 0 || size !in 1..100) throw InvalidCatalogQueryException("Invalid page or size")
        val orderBy = when (sort) {
            "createdAt,asc" -> "created_at ASC, id ASC"
            "rating,desc" -> "rating DESC, created_at DESC, id ASC"
            "rating,asc" -> "rating ASC, created_at DESC, id ASC"
            "createdAt,desc" -> "created_at DESC, id ASC"
            else -> throw InvalidCatalogQueryException("Invalid sort: $sort")
        }
        val exists = (jdbc.queryForObject("SELECT count(*) FROM catalog.products WHERE id = ?", Long::class.java, id) ?: 0L) > 0L
        if (!exists) throw ProductNotFoundException()

        val total = jdbc.queryForObject(
            "SELECT count(*) FROM catalog.reviews WHERE product_id = ? AND status = 'VISIBLE'",
            Long::class.java,
            id,
        ) ?: 0L
        val avg = jdbc.queryForObject(
            "SELECT coalesce(avg(rating)::double precision, 0.0) FROM catalog.reviews WHERE product_id = ? AND status = 'VISIBLE'",
            Double::class.java,
            id,
        ) ?: 0.0
        val dist = mutableMapOf("1" to 0, "2" to 0, "3" to 0, "4" to 0, "5" to 0)
        jdbc.query(
            "SELECT rating, count(*) AS cnt FROM catalog.reviews WHERE product_id = ? AND status = 'VISIBLE' GROUP BY rating",
            { rs -> dist[rs.getInt("rating").toString()] = rs.getInt("cnt") },
            id,
        )
        val items = jdbc.query(
            """
            SELECT id, product_id, author_id, author_name, rating, body_markdown, status, created_at, updated_at
            FROM catalog.reviews
            WHERE product_id = ? AND status = 'VISIBLE'
            ORDER BY $orderBy
            LIMIT ? OFFSET ?
            """.trimIndent(),
            { rs, _ -> mapReview(rs) },
            id,
            size,
            page.toLong() * size,
        )
        val enriched = attachMedia(items)

        val myReview = currentUserId?.let {
            jdbc.query(
                """
                SELECT id, product_id, author_id, author_name, rating, body_markdown, status, created_at, updated_at
                FROM catalog.reviews
                WHERE product_id = ? AND author_id = ? AND status <> 'DELETED'
                """.trimIndent(),
                { rs, _ -> mapReview(rs) },
                id,
                it,
            ).firstOrNull()?.let { r -> attachMedia(listOf(r)).first() }
        }
        val restriction = currentUserId?.let { authRestrictions.getActiveReviewRestriction(it) }

        return ReviewPageResponse(
            items = enriched,
            myReview = myReview,
            canReview = currentUserId != null && restriction == null,
            reviewRestrictionReason = restriction?.reason,
            page = page,
            size = size,
            total = total,
            ratingAvg = avg,
            ratingDistribution = dist,
        )
    }

    @PostMapping("/catalog/products/{id}/reviews", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @SecurityRequirement(name = "bearerAuth")
    @Transactional
    @Operation(operationId = "createProductReview", summary = "Оставить отзыв к товару (MAR-100 max)")
    fun create(
        @PathVariable id: UUID,
        @RequestBody body: SaveReviewRequest,
        @AuthenticationPrincipal principal: Any,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val currentUserId = requireNotNull(principalAccountId(principal)) { "Authenticated user required" }
        val restriction = authRestrictions.getActiveReviewRestriction(currentUserId)
        if (restriction != null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .contentType(MediaType.parseMediaType("application/problem+json"))
                .body(
                    ReviewForbiddenProblem(
                        detail = "Вам запрещено оставлять отзывы по причине: \"${restriction.reason}\"",
                        reason = restriction.reason,
                        expiresAt = restriction.expiresAt,
                        instance = request.requestURI,
                    ),
                )
        }
        validateReviewRequest(body)
        val exists = (jdbc.queryForObject("SELECT count(*) FROM catalog.products WHERE id = ?", Long::class.java, id) ?: 0L) > 0L
        if (!exists) throw ProductNotFoundException()
        val duplicate = (jdbc.queryForObject(
            "SELECT count(*) FROM catalog.reviews WHERE product_id = ? AND author_id = ?",
            Long::class.java,
            id,
            currentUserId,
        ) ?: 0L) > 0L
        if (duplicate) {
            return problem(HttpStatus.CONFLICT, "Conflict", "Вы уже оставляли отзыв к этому товару", request)
        }
        val reviewId = UUID.randomUUID()
        val now = Instant.now()
        jdbc.update(
            """
            INSERT INTO catalog.reviews(id, product_id, author_id, author_name, rating, body_markdown, status, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, 'VISIBLE', ?, ?)
            """.trimIndent(),
            reviewId,
            id,
            currentUserId,
            body.authorName?.trim()?.takeIf { it.isNotEmpty() },
            body.rating,
            body.bodyMarkdown?.trim()?.takeIf { it.isNotEmpty() },
            java.sql.Timestamp.from(now),
            java.sql.Timestamp.from(now),
        )
        syncReviewMedia(reviewId, body.mediaIds.orEmpty())
        recalculateProductRating(id)
        val created = fetchReviewById(reviewId)!!
        return ResponseEntity.status(HttpStatus.CREATED).body(attachMedia(listOf(created)).first())
    }

    @PatchMapping("/reviews/{reviewId}", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @SecurityRequirement(name = "bearerAuth")
    @Transactional
    @Operation(operationId = "updateReview", summary = "Изменить собственный отзыв")
    fun update(
        @PathVariable reviewId: UUID,
        @RequestBody body: SaveReviewRequest,
        @AuthenticationPrincipal principal: Any,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val currentUserId = requireNotNull(principalAccountId(principal)) { "Authenticated user required" }
        val existing = fetchReviewById(reviewId)
            ?: return problem(HttpStatus.NOT_FOUND, "Not Found", "Отзыв не найден", request)
        if (!principalIsAdmin(principal) && existing.authorId != currentUserId) {
            return problem(HttpStatus.FORBIDDEN, "Forbidden", "Редактировать можно только свой отзыв", request)
        }
        validateReviewRequest(body)
        jdbc.update(
            """
            UPDATE catalog.reviews
            SET rating = ?, body_markdown = ?, updated_at = CURRENT_TIMESTAMP
            WHERE id = ?
            """.trimIndent(),
            body.rating,
            body.bodyMarkdown?.trim()?.takeIf { it.isNotEmpty() },
            reviewId,
        )
        if (body.mediaIds != null) {
            syncReviewMedia(reviewId, body.mediaIds)
        }
        recalculateProductRating(existing.productId)
        return ResponseEntity.ok(attachMedia(listOf(fetchReviewById(reviewId)!!)).first())
    }

    @DeleteMapping("/reviews/{reviewId}")
    @SecurityRequirement(name = "bearerAuth")
    @Transactional
    @Operation(operationId = "deleteReview", summary = "Удалить свой отзыв (или любой — для ADMIN)")
    fun delete(
        @PathVariable reviewId: UUID,
        @AuthenticationPrincipal principal: Any,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val currentUserId = requireNotNull(principalAccountId(principal)) { "Authenticated user required" }
        val existing = fetchReviewById(reviewId)
            ?: return problem(HttpStatus.NOT_FOUND, "Not Found", "Отзыв не найден", request)
        if (!principalIsAdmin(principal) && existing.authorId != currentUserId) {
            return problem(HttpStatus.FORBIDDEN, "Forbidden", "Удалять можно только свой отзыв", request)
        }
        jdbc.update("DELETE FROM catalog.reviews WHERE id = ?", reviewId)
        recalculateProductRating(existing.productId)
        return ResponseEntity.noContent().build<Void>()
    }

    @GetMapping("/admin/reviews")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(operationId = "listAdminReviews", summary = "Список отзывов для админ-панели")
    fun listAdmin(
        @RequestParam(required = false) status: String?,
        @RequestParam(required = false) productId: UUID?,
        @RequestParam(required = false) authorId: UUID?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): AdminReviewPageResponse {
        if (page < 0 || size !in 1..100) throw InvalidCatalogQueryException("Invalid page or size")
        val conditions = mutableListOf("1 = 1")
        val params = mutableListOf<Any>()
        if (!status.isNullOrBlank()) {
            conditions.add("status = ?")
            params.add(status.trim())
        }
        if (productId != null) {
            conditions.add("product_id = ?")
            params.add(productId)
        }
        if (authorId != null) {
            conditions.add("author_id = ?")
            params.add(authorId)
        }
        val where = conditions.joinToString(" AND ")
        val total = jdbc.queryForObject("SELECT count(*) FROM catalog.reviews WHERE $where", Long::class.java, *params.toTypedArray()) ?: 0L
        val selectParams = params.toMutableList().apply {
            add(size)
            add(page.toLong() * size)
        }
        val items = jdbc.query(
            """
            SELECT id, product_id, author_id, author_name, rating, body_markdown, status, created_at, updated_at
            FROM catalog.reviews
            WHERE $where
            ORDER BY created_at DESC, id ASC
            LIMIT ? OFFSET ?
            """.trimIndent(),
            { rs, _ -> mapReview(rs) },
            *selectParams.toTypedArray(),
        )
        return AdminReviewPageResponse(items = attachMedia(items), page = page, size = size, total = total)
    }

    @PatchMapping("/admin/reviews/{reviewId}/status", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @SecurityRequirement(name = "bearerAuth")
    @Transactional
    @Operation(operationId = "updateReviewStatus", summary = "Скрыть, восстановить или удалить отзыв")
    fun updateStatus(
        @PathVariable reviewId: UUID,
        @RequestBody body: UpdateReviewStatusRequest,
        request: HttpServletRequest,
    ): ResponseEntity<*> {
        val status = body.status
        if (status !in setOf("VISIBLE", "HIDDEN", "DELETED")) {
            throw InvalidCatalogQueryException("status must be VISIBLE, HIDDEN or DELETED")
        }
        val existing = fetchReviewById(reviewId)
            ?: return problem(HttpStatus.NOT_FOUND, "Not Found", "Отзыв не найден", request)
        jdbc.update("UPDATE catalog.reviews SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?", status, reviewId)
        recalculateProductRating(existing.productId)
        return ResponseEntity.ok(attachMedia(listOf(fetchReviewById(reviewId)!!)).first())
    }

    private fun validateReviewRequest(body: SaveReviewRequest) {
        if (body.rating !in 1..5) throw InvalidCatalogQueryException("rating must be between 1 and 5")
        if ((body.bodyMarkdown?.length ?: 0) > 4000) throw InvalidCatalogQueryException("bodyMarkdown exceeds 4000 chars")
        if ((body.mediaIds?.size ?: 0) > 3) throw InvalidCatalogQueryException("At most 3 media attachments allowed (2 images + 1 video)")
    }

    private fun syncReviewMedia(reviewId: UUID, mediaIds: List<UUID>) {
        jdbc.update("DELETE FROM catalog.review_media WHERE review_id = ?", reviewId)
        mediaIds.distinct().forEachIndexed { idx, mediaId ->
            jdbc.update(
                "INSERT INTO catalog.review_media(review_id, media_id, sort_order) VALUES (?, ?, ?)",
                reviewId,
                mediaId,
                idx,
            )
        }
    }

    private fun recalculateProductRating(productId: UUID) {
        jdbc.update(
            """
            UPDATE catalog.products p
            SET rating_avg = coalesce((SELECT avg(r.rating)::double precision FROM catalog.reviews r WHERE r.product_id = p.id AND r.status = 'VISIBLE'), 0.0),
                reviews_count = (SELECT count(*)::int FROM catalog.reviews r WHERE r.product_id = p.id AND r.status = 'VISIBLE')
            WHERE p.id = ?
            """.trimIndent(),
            productId,
        )
        // Синхронизируем обновлённый рейтинг в Elasticsearch, чтобы sort=rating,desc работал актуально.
        jdbc.query(
            "SELECT id, seller_id, category_id, status, title, description, price, stock, rating_avg, reviews_count, created_at FROM catalog.products WHERE id = ?",
            { rs, _ ->
                ProductIndexEvent.Saved(
                    id = rs.getObject("id", UUID::class.java),
                    sellerId = rs.getObject("seller_id", UUID::class.java),
                    categoryId = rs.getObject("category_id", UUID::class.java),
                    status = ProductStatus.valueOf(rs.getString("status")),
                    title = rs.getString("title"),
                    description = rs.getString("description"),
                    price = rs.getLong("price"),
                    stock = rs.getInt("stock"),
                    ratingAvg = rs.getDouble("rating_avg"),
                    reviewsCount = rs.getInt("reviews_count"),
                    createdAt = rs.getTimestamp("created_at").toInstant(),
                )
            },
            productId,
        ).firstOrNull()?.let { events.publishEvent(it) }
    }

    private fun fetchReviewById(reviewId: UUID): ReviewResponse? =
        jdbc.query(
            """
            SELECT id, product_id, author_id, author_name, rating, body_markdown, status, created_at, updated_at
            FROM catalog.reviews WHERE id = ?
            """.trimIndent(),
            { rs, _ -> mapReview(rs) },
            reviewId,
        ).firstOrNull()

    private fun mapReview(rs: java.sql.ResultSet) = ReviewResponse(
        id = rs.getObject("id", UUID::class.java),
        productId = rs.getObject("product_id", UUID::class.java),
        authorId = rs.getObject("author_id", UUID::class.java),
        authorName = rs.getString("author_name"),
        rating = rs.getInt("rating"),
        bodyMarkdown = rs.getString("body_markdown"),
        media = emptyList(),
        status = rs.getString("status"),
        createdAt = rs.getTimestamp("created_at").toInstant(),
        updatedAt = rs.getTimestamp("updated_at").toInstant(),
    )

    private fun attachMedia(reviews: List<ReviewResponse>): List<ReviewResponse> {
        if (reviews.isEmpty()) return reviews
        val ids = reviews.map { it.id }
        val placeholders = ids.joinToString(",") { "?" }
        val grouped = mutableMapOf<UUID, MutableList<Pair<UUID, Int>>>()
        val allMediaIds = mutableListOf<UUID>()
        jdbc.query(
            "SELECT review_id, media_id, sort_order FROM catalog.review_media WHERE review_id IN ($placeholders) ORDER BY sort_order ASC",
            { rs ->
                val reviewId = rs.getObject("review_id", UUID::class.java)
                val mediaId = rs.getObject("media_id", UUID::class.java)
                allMediaIds.add(mediaId)
                grouped.computeIfAbsent(reviewId) { mutableListOf() }.add(mediaId to rs.getInt("sort_order"))
            },
            *ids.toTypedArray(),
        )
        val infoById = mediaEnricher.lookup(allMediaIds)
        return reviews.map { review ->
            review.copy(
                media = grouped[review.id].orEmpty().map { (mid, order) ->
                    mediaEnricher.toMediaItem(mid, order, infoById[mid])
                },
            )
        }
    }

    private fun problem(status: HttpStatus, title: String, detail: String, request: HttpServletRequest): ResponseEntity<ProblemResponse> =
        ResponseEntity.status(status).contentType(MediaType.parseMediaType("application/problem+json")).body(
            ProblemResponse("about:blank", title, status.value(), detail, request.requestURI, Instant.now()),
        )

    data class ReviewMediaRef(val mediaId: UUID, val sortOrder: Int)
    data class SaveReviewRequest(
        val rating: Int = 0,
        val bodyMarkdown: String? = null,
        val authorName: String? = null,
        val mediaIds: List<UUID>? = null,
    )
    data class UpdateReviewStatusRequest(val status: String? = null, val reason: String? = null)
    data class ReviewResponse(
        val id: UUID,
        val productId: UUID,
        val authorId: UUID,
        val authorName: String?,
        val rating: Int,
        val bodyMarkdown: String?,
        val media: List<ProductMediaItem>,
        val status: String,
        val createdAt: Instant,
        val updatedAt: Instant,
    )
    data class ReviewPageResponse(
        val items: List<ReviewResponse>,
        val myReview: ReviewResponse?,
        val canReview: Boolean,
        val reviewRestrictionReason: String?,
        val page: Int,
        val size: Int,
        val total: Long,
        val ratingAvg: Double,
        val ratingDistribution: Map<String, Int>,
    )
    data class AdminReviewPageResponse(val items: List<ReviewResponse>, val page: Int, val size: Int, val total: Long)
    data class ReviewForbiddenProblem(
        val type: String = "ReviewsRestricted",
        val title: String = "Forbidden",
        val status: Int = 403,
        val detail: String,
        val reason: String,
        val expiresAt: Instant?,
        val instance: String,
        val timestamp: Instant = Instant.now(),
    )
}
