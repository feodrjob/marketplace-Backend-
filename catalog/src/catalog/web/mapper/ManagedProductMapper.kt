package catalog.web.mapper

import catalog.domain.model.ProductModel
import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.ManagedProductSlice
import catalog.domain.repository.SellerShopLookup
import catalog.infrastructure.media.CatalogMediaEnricher
import catalog.web.dto.*
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class ManagedProductMapper(
    private val categories: CategoryRepository,
    private val sellers: SellerShopLookup,
    @param:Autowired(required = false) private val mediaEnricher: CatalogMediaEnricher? = null,
) {
    fun response(product: ProductModel): ManagedProductResponse {
        val category = checkNotNull(categories.findById(product.categoryId))
        val shop = sellers.findBySellerId(product.sellerId)
        val infoById = mediaEnricher?.lookup(product.images.map { it.mediaId }).orEmpty()
        return mapManaged(product, category.name, category.slug, shop?.companyName, shop?.description, infoById)
    }

    fun page(slice: ManagedProductSlice, query: ManagedPageQuery): ManagedProductPageResponse {
        if (slice.items.isEmpty()) {
            return ManagedProductPageResponse(emptyList(), query.page, query.size, slice.total)
        }
        val categoriesById = categories.findAll().associateBy { it.id }
        val shopsBySeller = slice.items.map { it.sellerId }.distinct().associateWith { sellers.findBySellerId(it) }
        val infoById = mediaEnricher?.lookup(slice.items.flatMap { p -> p.images.map { it.mediaId } }).orEmpty()
        val responses = slice.items.map { product ->
            val category = checkNotNull(categoriesById[product.categoryId])
            val shop = shopsBySeller[product.sellerId]
            mapManaged(product, category.name, category.slug, shop?.companyName, shop?.description, infoById)
        }
        return ManagedProductPageResponse(responses, query.page, query.size, slice.total)
    }

    fun page(products: List<ProductModel>, query: ManagedPageQuery): ManagedProductPageResponse {
        val offset = (query.page.toLong() * query.size).coerceAtMost(products.size.toLong()).toInt()
        val slice = products.drop(offset).take(query.size)
        val infoById = mediaEnricher?.lookup(slice.flatMap { p -> p.images.map { it.mediaId } }).orEmpty()
        val categoriesById = categories.findAll().associateBy { it.id }
        val shopsBySeller = slice.map { it.sellerId }.distinct().associateWith { sellers.findBySellerId(it) }
        val responses = slice.map { product ->
            val category = checkNotNull(categoriesById[product.categoryId])
            val shop = shopsBySeller[product.sellerId]
            mapManaged(product, category.name, category.slug, shop?.companyName, shop?.description, infoById)
        }
        return ManagedProductPageResponse(responses, query.page, query.size, products.size.toLong())
    }

    private fun mapManaged(
        product: ProductModel,
        categoryName: String,
        categorySlug: String,
        companyName: String?,
        sellerDescription: String?,
        infoById: Map<UUID, CatalogMediaEnricher.MediaFileInfo>,
    ): ManagedProductResponse = ManagedProductResponse(
        id = product.id,
        title = product.title,
        description = product.description,
        price = product.price,
        stock = product.stock,
        categoryId = product.categoryId,
        categoryName = categoryName,
        categorySlug = categorySlug,
        images = product.images.map { ProductImageResponse(it.mediaId, it.sortOrder) },
        sellerId = product.sellerId,
        companyName = companyName,
        sellerDescription = sellerDescription,
        status = product.status,
        createdAt = product.createdAt,
        updatedAt = product.updatedAt,
        media = product.images.map { img ->
            mediaEnricher?.toMediaItem(img.mediaId, img.sortOrder, infoById[img.mediaId])
                ?: ProductMediaItem(img.mediaId, img.sortOrder)
        },
        ratingAvg = product.ratingAvg,
        reviewsCount = product.reviewsCount,
        favoritesCount = product.favoritesCount,
        moderationCaseId = product.moderationCaseId,
        moderationComment = product.moderationComment,
        blockedReason = product.blockedReason,
    )
}
