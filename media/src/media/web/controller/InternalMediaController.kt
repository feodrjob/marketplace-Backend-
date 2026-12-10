package media.web.controller

import io.swagger.v3.oas.annotations.Hidden
import media.domain.repository.MediaRepository
import media.web.dto.ProblemResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.security.MessageDigest
import java.util.UUID

/** Owner metadata is available only to Catalog with a service token. */
@Hidden
@RestController
@RequestMapping("/internal/media")
class InternalMediaController(private val files: MediaRepository,
    @param:Value("\${media.catalog.internal-token:}") private val token: String) {
    @PostMapping("/lookup")
    fun lookup(@RequestHeader("X-Internal-Token", required = false) supplied: String?,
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
    data class FileResponse(val id: UUID, val ownerId: UUID, val status: String,
        val contentType: String, val sizeBytes: Long, val publicUrl: String?)
}
