package commerce.infrastructure.catalog

import commerce.exception.CommerceDependencyException
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.util.UUID

/** HTTP-клиент внутреннего API Catalog Service для пакетной валидации товаров. */
@Component
class CatalogInternalClient(
    @param:Qualifier("catalogRestClient") private val client: RestClient,
    @param:Value("\${commerce.catalog.internal-token:}") private val token: String,
) {
    fun validateBatch(productIds: Collection<UUID>): List<ValidatedProductDto> {
        if (productIds.isEmpty()) return emptyList()
        if (token.isBlank()) throw CommerceDependencyException("Catalog internal token is not configured")

        try {
            val response = client.post()
                .uri("/internal/products/validate-batch")
                .header("X-Internal-Token", token)
                .body(ValidateBatchRequest(productIds.distinct()))
                .retrieve()
                .body(ValidateBatchResponse::class.java)
                ?: throw CommerceDependencyException("Empty response from Catalog service")
            return response.items
        } catch (ex: RestClientException) {
            throw CommerceDependencyException("Catalog service is unavailable", ex)
        }
    }

    data class ValidateBatchRequest(val productIds: List<UUID>)

    data class ValidateBatchResponse(val items: List<ValidatedProductDto>)

    data class ValidatedProductDto(
        val productId: UUID,
        val sellerId: UUID,
        val companyName: String?,
        val title: String,
        val price: Long,
        val status: String,
        val available: Boolean,
        val imageMediaId: UUID?,
    )
}
