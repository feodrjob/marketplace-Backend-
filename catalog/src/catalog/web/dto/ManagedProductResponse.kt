package catalog.web.dto

import catalog.common.enums.ProductStatus
import java.time.Instant
import java.util.UUID

data class ManagedProductResponse(
    val id: UUID, val title: String, val description: String?, val price: Long,
    val categoryId: UUID, val categoryName: String, val categorySlug: String,
    val images: List<ProductImageResponse>, val sellerId: UUID,
    val companyName: String?, val sellerDescription: String?, val status: ProductStatus,
    val createdAt: Instant, val updatedAt: Instant,
)

data class ManagedProductPageResponse(
    val items: List<ManagedProductResponse>, val page: Int, val size: Int, val total: Long,
)
