package media.web.controller

import io.swagger.v3.oas.annotations.Hidden
import media.domain.model.MediaKind
import media.domain.model.MediaPurpose
import media.domain.repository.MediaRepository
import media.domain.service.MediaVariantBuilder
import media.web.dto.MediaVariantsDto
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
class InternalMediaController(
    private val files: MediaRepository,
    @param:Value("\${media.catalog.internal-token:}") private val token: String,
    @param:Value("\${media.imgproxy.base-url:}") private val imgproxyBaseUrl: String = "",
    @param:Value("\${media.storage.endpoint:}") private val internalEndpoint: String = "",
    @param:Value("\${media.storage.public-endpoint:}") private val publicEndpoint: String = "",
) {
    private val variantBuilder = MediaVariantBuilder(imgproxyBaseUrl, internalEndpoint, publicEndpoint)

    @PostMapping("/lookup")
    fun lookup(
        @RequestHeader("X-Internal-Token", required = false) supplied: String?,
        @RequestBody body: LookupRequest,
    ): ResponseEntity<*> {
        if (token.isBlank() || supplied == null || !MessageDigest.isEqual(token.toByteArray(), supplied.toByteArray()))
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(
                ProblemResponse(title = "Forbidden", status = 403, detail = "Internal service token required", instance = "/internal/media/lookup"),
            )
        return ResponseEntity.ok(
            LookupResponse(
                files.findByIds(body.ids).map {
                    val m = it.metadata
                    val variants = variantBuilder.build(m.kind, m.publicUrl, m.posterUrl)?.let { v ->
                        MediaVariantsDto(v.thumb, v.card, v.full, v.poster, v.original)
                    }
                    FileResponse(
                        id = m.id,
                        ownerId = it.ownerId,
                        status = m.status.name,
                        contentType = m.contentType,
                        sizeBytes = m.sizeBytes,
                        publicUrl = m.publicUrl,
                        kind = m.kind,
                        purpose = m.purpose,
                        durationSeconds = m.durationSeconds,
                        posterUrl = m.posterUrl,
                        variants = variants,
                    )
                },
            ),
        )
    }

    data class LookupRequest(val ids: List<UUID>)
    data class LookupResponse(val items: List<FileResponse>)
    data class FileResponse(
        val id: UUID,
        val ownerId: UUID,
        val status: String,
        val contentType: String,
        val sizeBytes: Long,
        val publicUrl: String?,
        val kind: MediaKind = MediaKind.fromContentType(contentType),
        val purpose: MediaPurpose = MediaPurpose.PRODUCT,
        val durationSeconds: Double? = null,
        val posterUrl: String? = null,
        val variants: MediaVariantsDto? = null,
    )
}
