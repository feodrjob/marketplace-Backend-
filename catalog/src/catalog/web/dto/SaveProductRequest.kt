package catalog.web.dto

import catalog.domain.model.ProductDraft
import catalog.exception.InvalidProductCommandException
import io.swagger.v3.oas.annotations.media.Schema
import java.util.UUID

@Schema(requiredProperties = ["title", "price", "categoryId"])
data class SaveProductRequest(
    @field:Schema(minLength = 1, maxLength = 255, description = "Trimmed before validation") val title: String? = null,
    val description: String? = null,
    @field:Schema(minimum = "1") val price: Long = 0,
    val categoryId: UUID? = null,
    @field:io.swagger.v3.oas.annotations.media.ArraySchema(uniqueItems = true) val imageIds: List<UUID>? = null,
    @field:io.swagger.v3.oas.annotations.media.ArraySchema(uniqueItems = true) val mediaIds: List<UUID>? = null,
    @field:Schema(minimum = "0", description = "Stock quantity; 0 sets status to HIDDEN") val stock: Int = 0,
    @field:Schema(description = "Required only for admin create; forbidden for seller and updates") val sellerId: UUID? = null,
) {
    fun draft(): ProductDraft {
        val media = mediaIds ?: imageIds
        if (media != null && media.size > MAX_PRODUCT_MEDIA) {
            throw InvalidProductCommandException("Maximum $MAX_PRODUCT_MEDIA media files allowed per product")
        }
        return ProductDraft(
            title,
            description,
            price,
            categoryId ?: throw InvalidProductCommandException("Category is required"),
            media,
            stock,
        )
    }

    companion object {
        const val MAX_PRODUCT_MEDIA = 10
    }
}
