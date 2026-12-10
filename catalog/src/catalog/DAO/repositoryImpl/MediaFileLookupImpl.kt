package catalog.DAO.repositoryImpl

import catalog.domain.model.MediaFile
import catalog.domain.repository.MediaFileLookup
import catalog.exception.CatalogDependencyException
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.util.UUID

@Component
class MediaFileLookupImpl(@param:Qualifier("mediaRestClient") private val client: RestClient,
    @param:Value("\${catalog.media.internal-token:}") private val token: String) : MediaFileLookup {
    override fun findByIds(ids: Collection<UUID>): List<MediaFile> {
        if (ids.isEmpty()) return emptyList()
        if (token.isBlank()) throw CatalogDependencyException("Media service token is not configured")
        val response = client.post().uri("/internal/media/lookup").header("X-Internal-Token", token)
            .body(mapOf("ids" to ids)).retrieve().body(LookupResponse::class.java)
            ?: throw CatalogDependencyException("Empty Media response")
        if (response.items.map { it.id }.toSet().size != response.items.size || response.items.any { it.id !in ids })
            throw CatalogDependencyException("Invalid Media response")
        return response.items.map { MediaFile(it.id, it.ownerId, it.status == "CONFIRMED") }
    }
    data class LookupResponse(val items: List<FileResponse>)
    data class FileResponse(val id: UUID, val ownerId: UUID, val status: String)
}
