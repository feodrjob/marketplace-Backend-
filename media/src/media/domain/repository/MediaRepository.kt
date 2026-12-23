package media.domain.repository

import media.domain.model.MediaFile
import java.util.UUID

interface MediaRepository {
    fun insert(file: MediaFile)
    fun find(id: UUID): MediaFile?
    fun findByIds(ids: Collection<UUID>): List<MediaFile> = ids.distinct().mapNotNull { find(it) }
    /** Удерживает блокировку строки и транзакцию до завершения действия. */
    fun <T : Any> withLocked(id: UUID, action: (MediaFile) -> T): T
    fun save(file: MediaFile)
    fun delete(id: UUID)
}
