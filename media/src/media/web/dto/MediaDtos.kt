package media.web.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size
import media.domain.model.MediaKind
import media.domain.model.MediaPurpose
import media.domain.model.MediaStatus
import java.time.Instant
import java.util.UUID

data class UploadRequest(
    @field:NotBlank @field:Size(max = 255)
    @field:Schema(description = "Имя файла без пути", example = "photo.webp", requiredMode = Schema.RequiredMode.REQUIRED)
    val fileName: String,
    @field:NotBlank
    @field:Schema(
        allowableValues = ["image/jpeg", "image/png", "image/webp", "video/mp4", "video/webm", "video/quicktime"],
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val contentType: String,
    @field:Positive
    @field:Schema(description = "Точный размер файла (до 10 MiB для фото, до 50 MiB для видео)", minimum = "1", maximum = "52428800", requiredMode = Schema.RequiredMode.REQUIRED)
    val sizeBytes: Long,
    @field:Schema(description = "Назначение файла (PRODUCT или REVIEW)", defaultValue = "PRODUCT")
    val purpose: MediaPurpose = MediaPurpose.PRODUCT,
)

data class MediaVariantsDto(
    val thumb: String? = null,
    val card: String? = null,
    val full: String? = null,
    val poster: String? = null,
    val original: String? = null,
)

@Schema(requiredProperties = ["mediaId", "kind", "uploadUrl", "expiresAt"])
data class UploadResponse(
    val mediaId: UUID,
    val kind: MediaKind,
    val uploadUrl: String,
    val expiresAt: Instant,
)

@Schema(requiredProperties = ["id", "kind", "status"])
data class ConfirmResponse(
    val id: UUID,
    val kind: MediaKind,
    val publicUrl: String?,
    val posterUrl: String?,
    val variants: MediaVariantsDto?,
    val status: MediaStatus,
)

@Schema(requiredProperties = ["id", "kind", "purpose", "fileName", "contentType", "sizeBytes", "publicUrl", "status"])
data class MediaResponse(
    val id: UUID,
    val kind: MediaKind,
    val purpose: MediaPurpose,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val width: Int? = null,
    val height: Int? = null,
    val durationSeconds: Double? = null,
    @field:Schema(types = ["string", "null"], description = "null до подтверждения загрузки")
    val publicUrl: String?,
    val posterUrl: String? = null,
    val variants: MediaVariantsDto? = null,
    val status: MediaStatus,
    val failureReason: String? = null,
)

data class MediaBatchRequest(
    @field:NotEmpty @field:Size(max = 100)
    val mediaIds: List<UUID>,
)

data class MediaBatchResponse(
    val items: List<MediaResponse>,
)

@Schema(requiredProperties = ["type", "title", "status", "detail", "instance", "timestamp"])
data class ProblemResponse(
    val type: String = "about:blank",
    val title: String,
    val status: Int,
    val detail: String,
    val instance: String,
    val timestamp: Instant = Instant.now(),
)
