package media.web.mapper

import media.domain.model.*
import media.web.dto.*
import org.springframework.stereotype.Component

@Component
class MediaDtoMapper {
    fun toCommand(request: UploadRequest) = UploadCommand(request.fileName, request.contentType, request.sizeBytes)
    fun toResponse(ticket: UploadTicket) = UploadResponse(ticket.mediaId, ticket.uploadUrl, ticket.expiresAt)
    fun toResponse(file: MediaMetadata) = MediaResponse(
        file.id, file.fileName, file.contentType, file.sizeBytes, file.publicUrl, file.status,
    )
    fun toConfirmedResponse(file: MediaMetadata) = ConfirmResponse(
        file.id, checkNotNull(file.publicUrl), file.status,
    )
}
