package catalog.infrastructure.media

import catalog.web.dto.MediaVariantsResponse
import catalog.web.dto.ProductMediaItem
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.util.UUID

/**
 * Пакетно обогащает ссылки на медиа (товаров, избранного, отзывов, подсказок)
 * реальными kind, contentType, posterUrl и variants через POST /internal/media/lookup.
 */
@Component
class CatalogMediaEnricher(
    @param:Qualifier("mediaRestClient") private val mediaClient: RestClient,
    @param:Value("\${catalog.media.internal-token:}") private val internalToken: String,
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    fun lookup(mediaIds: Collection<UUID>): Map<UUID, MediaFileInfo> {
        val unique = mediaIds.distinct()
        if (unique.isEmpty() || internalToken.isBlank()) return emptyMap()
        return try {
            val response = mediaClient.post()
                .uri("/internal/media/lookup")
                .header("X-Internal-Token", internalToken)
                .body(LookupRequest(unique))
                .retrieve()
                .body(LookupResponse::class.java)
            response?.items?.associateBy { it.id }.orEmpty()
        } catch (ex: Exception) {
            logger.warn("Failed to enrich {} media items via Media Service: {}", unique.size, ex.message)
            emptyMap()
        }
    }

    fun toMediaItem(mediaId: UUID, sortOrder: Int, info: MediaFileInfo?): ProductMediaItem {
        if (info == null) {
            return ProductMediaItem(mediaId = mediaId, sortOrder = sortOrder)
        }
        val variants = info.variants?.let {
            MediaVariantsResponse(
                thumb = it.thumb,
                card = it.card,
                full = it.full,
                poster = it.poster,
                original = it.original,
            )
        } ?: info.publicUrl?.let { url ->
            MediaVariantsResponse(
                thumb = info.posterUrl ?: url,
                card = info.posterUrl ?: url,
                full = url,
                poster = info.posterUrl,
                original = url,
            )
        }
        return ProductMediaItem(
            mediaId = mediaId,
            sortOrder = sortOrder,
            kind = info.kind ?: if (info.contentType.startsWith("video/")) "VIDEO" else "IMAGE",
            contentType = info.contentType,
            posterUrl = info.posterUrl,
            variants = variants,
        )
    }

    fun thumbnailUrl(info: MediaFileInfo?): String? {
        if (info == null) return null
        val isVideo = info.kind == "VIDEO" || info.contentType.startsWith("video/")
        return if (isVideo) {
            info.posterUrl ?: info.variants?.poster
        } else {
            info.variants?.thumb ?: info.variants?.card ?: info.publicUrl
        }
    }

    data class LookupRequest(val ids: List<UUID>)
    data class LookupResponse(val items: List<MediaFileInfo>)
    data class MediaFileInfo(
        val id: UUID,
        val status: String,
        val contentType: String,
        val publicUrl: String?,
        val kind: String? = null,
        val posterUrl: String? = null,
        val variants: MediaVariantsResponse? = null,
    )
}
