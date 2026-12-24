package catalog.web.mapper

import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductPage
import catalog.domain.model.PublicProductCard
import catalog.infrastructure.media.CatalogMediaEnricher
import catalog.web.dto.ProductImageResponse
import catalog.web.dto.ProductPageResponse
import catalog.web.dto.ProductResponse
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

/**
 * Преобразует карточки товаров в DTO с пакетным обогащением медиа через Media Service.
 */
@Component
class ProductDtoMapper(
    @param:Autowired(required = false) private val mediaEnricher: CatalogMediaEnricher? = null,
) {
    fun toResponse(page: ProductPage): ProductPageResponse = ProductPageResponse(
        items = toResponseList(page.items),
        page = page.page,
        size = page.size,
        total = page.total,
    )

    fun toResponse(product: PublicProductCard): ProductResponse {
        val infoById = mediaEnricher?.lookup(product.images.map { it.mediaId }).orEmpty()
        return mapProduct(product, infoById)
    }

    fun toResponseList(products: List<PublicProductCard>): List<ProductResponse> {
        val allMediaIds = products.flatMap { p -> p.images.map { it.mediaId } }
        val infoById = mediaEnricher?.lookup(allMediaIds).orEmpty()
        return products.map { mapProduct(it, infoById) }
    }

    private fun mapProduct(
        product: PublicProductCard,
        infoById: Map<java.util.UUID, CatalogMediaEnricher.MediaFileInfo>,
    ): ProductResponse = ProductResponse(
        id = product.id,
        title = product.title,
        description = product.description,
        price = product.price,
        stock = product.stock,
        categoryId = product.categoryId,
        categoryName = product.categoryName,
        categorySlug = product.categorySlug,
        images = product.images.map { toImageResponse(it) },
        media = product.images.map { img ->
            mediaEnricher?.toMediaItem(img.mediaId, img.sortOrder, infoById[img.mediaId])
                ?: catalog.web.dto.ProductMediaItem(img.mediaId, img.sortOrder)
        },
        sellerId = product.sellerId,
        companyName = product.companyName,
        sellerDescription = product.sellerDescription,
        ratingAvg = product.ratingAvg,
        reviewsCount = product.reviewsCount,
        createdAt = product.createdAt,
        updatedAt = product.updatedAt,
    )

    private fun toImageResponse(image: ProductImageRef): ProductImageResponse =
        ProductImageResponse(mediaId = image.mediaId, sortOrder = image.sortOrder)
}
