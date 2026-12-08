package media.DAO.repositoryImpl

import media.domain.repository.ProductImageUsage
import media.exception.*
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.util.UUID

@Component
class ProductImageUsageImpl(
    private val catalogClient: RestClient,
    @Value("\${media.catalog.internal-token}") private val token: String,
) : ProductImageUsage {
    override fun isUsed(mediaId: UUID): Boolean {
        if (token.isBlank()) throw MediaException(MediaError.UNAVAILABLE, "Catalog usage check is not configured")
        try {
            val result = catalogClient.get().uri("/internal/media/{id}/usage", mediaId)
                .header("X-Internal-Token", token).retrieve().body(UsageResponse::class.java)
            return result?.inUse ?: throw IllegalStateException("Empty usage response")
        } catch (_: Exception) {
            throw MediaException(MediaError.UNAVAILABLE, "Catalog usage check is temporarily unavailable")
        }
    }

    data class UsageResponse(val inUse: Boolean?)
}
