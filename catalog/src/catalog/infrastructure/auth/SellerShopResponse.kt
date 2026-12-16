package catalog.infrastructure.auth

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonProperty
import java.util.UUID

/**
 * Описывает публичный ответ сервиса Auth.
 */
data class SellerShopResponse @JsonCreator constructor(
    @param:JsonProperty("sellerId") val sellerId: UUID,
    @param:JsonProperty("companyName") val companyName: String,
    @param:JsonProperty("description") val description: String?,
)

data class PublicSellerPagePayload @JsonCreator constructor(
    @param:JsonProperty("items") val items: List<SellerShopResponse>,
    @param:JsonProperty("page") val page: Int,
    @param:JsonProperty("size") val size: Int,
    @param:JsonProperty("total") val total: Long,
)
