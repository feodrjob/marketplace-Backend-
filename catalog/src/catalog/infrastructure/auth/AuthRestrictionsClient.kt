package catalog.infrastructure.auth

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.time.Instant
import java.util.UUID

/** Клиент для проверки ограничений пользователей и наложения банов в Auth Service. */
@Component
class AuthRestrictionsClient(
    @param:Qualifier("authRestClient") private val auth: RestClient,
    @param:Value("\${catalog.auth.internal-token:}") private val internalToken: String,
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    fun getActiveReviewRestriction(userId: UUID): RestrictionInfo? {
        if (internalToken.isBlank()) return null
        return try {
            val response = auth.get()
                .uri("/internal/users/{userId}/restrictions", userId)
                .header("X-Internal-Token", internalToken)
                .retrieve()
                .body(InternalRestrictionsResponse::class.java)
            response?.restrictions?.firstOrNull { it.type == "REVIEWS" }
        } catch (ex: Exception) {
            logger.warn("Could not check review restrictions in Auth for {}: {}", userId, ex.message)
            null
        }
    }

    fun applyRestriction(
        userId: UUID,
        type: String,
        reason: String,
        expiresAt: Instant?,
        adminBearerHeader: String,
    ) {
        auth.post()
            .uri("/api/v1/admin/users/{userId}/restrictions", userId)
            .header("Authorization", adminBearerHeader)
            .body(ApplyRestrictionPayload(type = type, reason = reason, expiresAt = expiresAt))
            .retrieve()
            .toBodilessEntity()
    }

    data class RestrictionInfo(
        val id: UUID,
        val type: String,
        val reason: String,
        val expiresAt: Instant?,
    )

    data class InternalRestrictionsResponse(
        val userId: UUID,
        val status: String,
        val restrictions: List<RestrictionInfo>,
    )

    data class ApplyRestrictionPayload(
        val type: String,
        val reason: String,
        val expiresAt: Instant?,
    )
}
