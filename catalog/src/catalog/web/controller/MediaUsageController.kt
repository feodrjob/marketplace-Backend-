package catalog.web.controller

import catalog.infrastructure.persistence.repository.ProductImageRepository
import catalog.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.*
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
    @Value("\${catalog.media.internal-token:}") private val token: String,
) {
    @GetMapping("/{mediaId}/usage")
    fun usage(@PathVariable mediaId: UUID, @RequestHeader("X-Internal-Token", required = false) supplied: String?): ResponseEntity<*> {
        if (token.isBlank() || supplied == null || !MessageDigest.isEqual(token.toByteArray(), supplied.toByteArray())) {
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
                ProblemResponse("about:blank", "Forbidden", 403, "Internal service token required", "/internal/media/$mediaId/usage", Instant.now()),
            )
        }
        return ResponseEntity.ok(UsageResponse(images.existsByIdMediaId(mediaId)))
    }

    data class UsageResponse(val inUse: Boolean)
}
