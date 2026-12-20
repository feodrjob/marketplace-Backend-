package media.web.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import media.domain.repository.MediaRepository
import media.web.dto.ProblemResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.security.MessageDigest
import java.util.UUID

/** Owner metadata is available only to Catalog with a service token. */
@RestController
@RequestMapping("/internal/media")
class InternalMediaController(private val files: MediaRepository,
    @param:Value("\${media.catalog.internal-token:}") private val token: String) {
    @PostMapping("/lookup")
    @Operation(operationId = "lookupMedia", summary = "Метаданные изображений для Catalog. Неизвестные ID пропускаются.",
        security = [SecurityRequirement(name = "internalToken")])
    @ApiResponse(responseCode = "200", description = "Найденные изображения",
        content = [Content(mediaType = "application/json", schema = Schema(implementation = LookupResponse::class))])
    @ApiResponse(responseCode = "400", description = "Некорректный запрос",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "403", description = "Требуется межсервисный токен Media и Catalog",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    @ApiResponse(responseCode = "503", description = "Сервис недоступен",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemResponse::class))])
    fun lookup(@Parameter(hidden = true) @RequestHeader("X-Internal-Token", required = false) supplied: String?,
        @RequestBody body: LookupRequest): ResponseEntity<*> {
        if (token.isBlank() || supplied == null || !MessageDigest.isEqual(token.toByteArray(), supplied.toByteArray()))
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
                ProblemResponse(title = "Forbidden", status = 403, detail = "Internal service token required", instance = "/internal/media/lookup"))
        return ResponseEntity.ok(LookupResponse(body.ids.distinct().mapNotNull { id -> files.find(id) }.map {
            FileResponse(it.metadata.id, it.ownerId, it.metadata.status.name,
                it.metadata.contentType, it.metadata.sizeBytes, it.metadata.publicUrl)
        }))
    }
    data class LookupRequest(val ids: List<UUID>)
    data class LookupResponse(val items: List<FileResponse>)
    @Schema(requiredProperties = ["id", "ownerId", "status", "contentType", "sizeBytes", "publicUrl"])
    data class FileResponse(val id: UUID, val ownerId: UUID, @field:Schema(allowableValues = ["PENDING", "CONFIRMED"]) val status: String,
        val contentType: String, val sizeBytes: Long, val publicUrl: String?)
}
