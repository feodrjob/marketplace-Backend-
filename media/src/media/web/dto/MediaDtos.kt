package media.web.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size
import media.domain.model.MediaStatus
import java.time.Instant
import java.util.UUID

data class UploadRequest(
    @field:NotBlank @field:Size(max = 255)
    @field:Schema(description = "Имя файла без пути", example = "photo.webp", requiredMode = Schema.RequiredMode.REQUIRED)
    val fileName: String,
    @field:NotBlank
    @field:Schema(allowableValues = ["image/jpeg", "image/png", "image/webp"], requiredMode = Schema.RequiredMode.REQUIRED)
    val contentType: String,
    @field:Positive
    @field:Schema(description = "Точный размер файла, не более 10 MiB", minimum = "1", maximum = "10485760", requiredMode = Schema.RequiredMode.REQUIRED)
    val sizeBytes: Long,
)

@Schema(requiredProperties = ["mediaId", "uploadUrl", "expiresAt"])
data class UploadResponse(val mediaId: UUID, val uploadUrl: String, val expiresAt: Instant)

@Schema(requiredProperties = ["id", "publicUrl", "status"])
data class ConfirmResponse(val id: UUID, val publicUrl: String, val status: MediaStatus)

@Schema(requiredProperties = ["id", "fileName", "contentType", "sizeBytes", "publicUrl", "status"])
data class MediaResponse(
    val id: UUID,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    @field:Schema(types = ["string", "null"], description = "null до подтверждения загрузки")
    val publicUrl: String?,
    val status: MediaStatus,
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
