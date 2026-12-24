package media.web.mapper

import media.domain.model.*
import media.web.dto.*
import org.springframework.stereotype.Component

@Component
class MediaDtoMapper {
    fun toCommand(request: UploadRequest) =
        UploadCommand(request.fileName, request.contentType, request.sizeBytes, request.purpose)

    fun toResponse(ticket: UploadTicket) =
        UploadResponse(ticket.mediaId, ticket.kind, ticket.uploadUrl, ticket.expiresAt)

    fun toResponse(file: MediaMetadata) = MediaResponse(
        id = file.id,
        kind = file.kind,
        purpose = file.purpose,
        fileName = file.fileName,
        contentType = file.contentType,
        sizeBytes = file.sizeBytes,
        width = file.width,
        height = file.height,
        durationSeconds = file.durationSeconds,
        publicUrl = file.publicUrl,
        posterUrl = file.posterUrl,
        variants = file.variants?.let(::toVariantsDto),
        status = file.status,
        failureReason = file.failureReason,
    )

    fun toConfirmedResponse(file: MediaMetadata) = ConfirmResponse(
        id = file.id,
        kind = file.kind,
        publicUrl = file.publicUrl,
        posterUrl = file.posterUrl,
        variants = file.variants?.let(::toVariantsDto),
        status = file.status,
    )

    fun toVariantsDto(variants: MediaVariants) = MediaVariantsDto(
        thumb = variants.thumb,
        card = variants.card,
        full = variants.full,
        poster = variants.poster,
        original = variants.original,
    )
}
