package media.domain.service

import media.domain.model.*
import java.util.UUID

/** Порт бизнес-слоя. HTTP DTO и JWT не передаются в домен. */
interface MediaService {
    fun initiate(command: UploadCommand, actor: MediaActor): UploadTicket
    fun confirm(id: UUID, actor: MediaActor): MediaMetadata
    fun find(id: UUID): MediaMetadata
    fun findBatch(ids: Collection<UUID>): List<MediaMetadata> = ids.distinct().mapNotNull { runCatching { find(it) }.getOrNull() }
    fun delete(id: UUID, actor: MediaActor)
}
