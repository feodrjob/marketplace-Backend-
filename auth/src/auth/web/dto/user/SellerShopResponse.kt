package auth.web.dto.user

import io.swagger.v3.oas.annotations.media.Schema
import java.util.UUID

/**
 * Публичные данные магазина для каталога.
 */
@Schema(requiredProperties = ["sellerId", "companyName", "description"])
data class SellerShopResponse(
    val sellerId: UUID,
    val companyName: String,
    val description: String?,
)
