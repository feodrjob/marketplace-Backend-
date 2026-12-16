package commerce.infrastructure.catalog

import commerce.exception.BusinessConflictException
import commerce.exception.CommerceDependencyException
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

/** HTTP-клиент внутреннего API Catalog Service для пакетной валидации и управления остатками товаров. */
@Component
class CatalogInternalClient(
    @param:Qualifier("catalogRestClient") private val client: RestClient,
    @param:Value("\${commerce.catalog.internal-token:}") private val token: String,
    private val jsonMapper: JsonMapper = JsonMapper.builder().build(),
) {
    fun validateBatch(productIds: Collection<UUID>): List<ValidatedProductDto> {
        if (productIds.isEmpty()) return emptyList()
        requireToken()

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

    fun reserveStock(items: List<StockAdjustmentEntry>) {
        if (items.isEmpty()) return
        requireToken()

        try {
            client.post()
                .uri("/internal/products/reserve-stock")
                .header("X-Internal-Token", token)
                .body(StockAdjustmentRequest(items))
                .retrieve()
                .toBodilessEntity()
        } catch (ex: RestClientResponseException) {
            if (ex.statusCode.value() == 409) {
                throw BusinessConflictException(extractDetail(ex.responseBodyAsString) ?: "Недостаточно товара на складе")
            }
            throw CommerceDependencyException("Catalog service error during reserve-stock: ${ex.statusCode}", ex)
        } catch (ex: RestClientException) {
            throw CommerceDependencyException("Catalog service is unavailable", ex)
        }
    }

    fun releaseStock(items: List<StockAdjustmentEntry>) {
        if (items.isEmpty()) return
        requireToken()

        try {
            client.post()
                .uri("/internal/products/release-stock")
                .header("X-Internal-Token", token)
                .body(StockAdjustmentRequest(items))
                .retrieve()
                .toBodilessEntity()
        } catch (ex: RestClientException) {
            throw CommerceDependencyException("Catalog service is unavailable during release-stock", ex)
        }
    }

    private fun requireToken() {
        if (token.isBlank()) throw CommerceDependencyException("Catalog internal token is not configured")
    }

    private fun extractDetail(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        return try {
            jsonMapper.readTree(rawBody)["detail"]?.asString()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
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
        val stock: Int,
        val status: String,
        val available: Boolean,
        val imageMediaId: UUID?,
    )

    data class StockAdjustmentEntry(val productId: UUID, val quantity: Int)

    data class StockAdjustmentRequest(val items: List<StockAdjustmentEntry>)
}
