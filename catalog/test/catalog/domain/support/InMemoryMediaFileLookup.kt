package catalog.domain.support

import catalog.domain.model.MediaFile
import catalog.domain.repository.MediaFileLookup
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Память для проверки права на изображение.
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see MediaFileLookup
 */
class InMemoryMediaFileLookup : MediaFileLookup {
    private val files = ConcurrentHashMap<UUID, MediaFile>()

    fun save(file: MediaFile) {
        files[file.id] = file
    }

    override fun findByIds(ids: Collection<UUID>): List<MediaFile> {
        return ids.mapNotNull { id -> files[id] }
    }
}
