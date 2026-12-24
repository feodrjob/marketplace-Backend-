package catalog.web.controller

import catalog.infrastructure.persistence.repository.ProductImageRepository
import catalog.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.*
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.*
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** Служебная проверка ссылок во всех товарах, включая HIDDEN и ARCHIVED. */
@Hidden
@RestController
@RequestMapping("/internal/media")
class MediaUsageController(
    private val images: ProductImageRepository,
    private val jdbc: JdbcTemplate,
    @Value("\${catalog.media.internal-token:}") private val token: String,
) {
    @GetMapping("/{mediaId}/usage")
    fun usage(@PathVariable mediaId: UUID, @RequestHeader("X-Internal-Token", required = false) supplied: String?): ResponseEntity<*> {
        if (token.isBlank() || supplied == null || !MessageDigest.isEqual(token.toByteArray(), supplied.toByteArray())) {
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
                ProblemResponse("about:blank", "Forbidden", 403, "Internal service token required", "/internal/media/$mediaId/usage", Instant.now()),
            )
        }
        val usedInProduct = images.existsByIdMediaId(mediaId)
        val usedInReview = (jdbc.queryForObject("SELECT count(*) FROM catalog.review_media WHERE media_id = ?", Long::class.java, mediaId) ?: 0L) > 0L
        return ResponseEntity.ok(UsageResponse(usedInProduct || usedInReview))
    }

    data class UsageResponse(val inUse: Boolean)
}
