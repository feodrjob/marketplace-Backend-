package catalog.web.dto

import catalog.domain.model.ProductDraft
import catalog.exception.InvalidProductCommandException
import io.swagger.v3.oas.annotations.media.Schema
import java.util.UUID

@Schema(requiredProperties = ["title", "price", "categoryId"])
data class SaveProductRequest(
    @field:Schema(minLength = 1, maxLength = 255, description = "Trimmed before validation") val title: String? = null,
    val description: String? = null,
    @field:Schema(minimum = "1", type = "integer") val price: Long? = null,
    val categoryId: UUID? = null,
    @field:io.swagger.v3.oas.annotations.media.ArraySchema(uniqueItems = true) val imageIds: List<UUID>? = null,
    @field:Schema(description = "Required only for admin create; forbidden for seller and updates") val sellerId: UUID? = null,
) {
    fun draft(): ProductDraft = ProductDraft(title, description,
        price ?: throw InvalidProductCommandException("Price is required"),
        categoryId ?: throw InvalidProductCommandException("Category is required"), imageIds)
}
