package catalog.web.controller

import catalog.infrastructure.persistence.repository.ProductImageRepository
import catalog.web.dto.error.ProblemResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.*
import org.springframework.web.bind.annotation.*
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** Служебная проверка ссылок во всех товарах, включая HIDDEN и ARCHIVED. */
@RestController
@RequestMapping("/internal/media")
class MediaUsageController(
    private val images: ProductImageRepository,
    @param:Value("\${catalog.media.internal-token:}") private val token: String,
) {
    @GetMapping("/{mediaId}/usage")
    @Operation(operationId = "getMediaUsage", summary = "Проверить привязку файла к товару в любом статусе.",
        security = [SecurityRequirement(name = "internalToken")])
    @ApiResponse(responseCode = "200", description = "Признак использования файла",
        content = [Content(mediaType = "application/json", schema = Schema(implementation = UsageResponse::class))])
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "403", description = "Требуется межсервисный токен Media и Catalog",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "503", description = "Сервис недоступен",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun usage(@PathVariable mediaId: UUID, @Parameter(hidden = true) @RequestHeader("X-Internal-Token", required = false) supplied: String?): ResponseEntity<*> {
        if (token.isBlank() || supplied == null || !MessageDigest.isEqual(token.toByteArray(), supplied.toByteArray())) {
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
                ProblemResponse("about:blank", "Forbidden", 403, "Internal service token required", "/internal/media/$mediaId/usage", Instant.now()),
            )
        }
        return ResponseEntity.ok(UsageResponse(images.existsByIdMediaId(mediaId)))
    }

    data class UsageResponse(val inUse: Boolean)
}
