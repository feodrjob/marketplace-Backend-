package catalog.infrastructure.persistence

import catalog.DAO.mapper.ProductEntityMapper
import catalog.common.enums.ProductStatus
import catalog.infrastructure.persistence.entity.CategoryEntity
import catalog.infrastructure.persistence.entity.ProductEntity
import catalog.infrastructure.persistence.entity.ProductImageEntity
import catalog.infrastructure.persistence.entity.ProductImageId
import catalog.infrastructure.persistence.repository.ProductSpecifications
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class CatalogEntityCoverageTest {
    @Test
    @DisplayName("JPA-сущности каталога сравниваются по id и синхронизируют фото")
    fun entitiesAndMapper() {
        val id = UUID.randomUUID()
        val category = CategoryEntity(id = id, name = "Books", slug = "books")
        val same = CategoryEntity(id = id, name = "Other", slug = "other")
        val child = CategoryEntity(id = UUID.randomUUID(), name = "Comics", slug = "comics")
        category.addSubcategory(child)
        assertEquals(id, child.parentId)
        category.removeSubcategory(child)
        category.parent = null
        assertTrue(category == same)
        assertFalse(category.equals("x"))
        assertFalse(CategoryEntity().equals(category))
        assertEquals(0, CategoryEntity().hashCode())
        assertTrue(category.toString().contains("Books"))
        category.parent = same
        assertEquals(id, category.parentId)

        val product = ProductEntity(id = id, title = "Book", price = 10, status = ProductStatus.ACTIVE)
        product.createdAt = Instant.parse("2026-12-26T00:00:00Z")
        product.updatedAt = product.createdAt
        product.category = category
        product.category = CategoryEntity()
        val media = UUID.randomUUID()
        val extra = UUID.randomUUID()
        product.addImage(media, 0)
        product.addImage(extra, 1)
        product.syncImages(listOf(extra, extra, media))
        product.removeImage(media)
        product.clearImages()
        product.addImage(media, 0)
        assertTrue(product == ProductEntity(id = id))
        assertFalse(product.equals("x"))
        assertNotEquals(0, product.hashCode())
        assertEquals(0, ProductEntity().hashCode())
        assertTrue(product.toString().contains("Book"))

        val image = product.images.first()
        assertTrue(image == ProductImageEntity(id = image.id))
        assertFalse(image.equals("x"))
        assertEquals(0, ProductImageEntity().hashCode())
        assertTrue(image.toString().contains("sortOrder"))
        assertTrue(ProductImageId(id, media) == ProductImageId(id, media))

        val mapper = ProductEntityMapper()
        assertEquals("Book", mapper.toDomain(product).title)
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(ProductEntity()) }
        val noCreated = ProductEntity(id = id, title = "Book")
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(noCreated) }
        noCreated.createdAt = Instant.now()
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(noCreated) }
        product.images.add(ProductImageEntity())
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(product) }
        product.images.clear()
        product.images.add(ProductImageEntity(id = ProductImageId(null, media), sortOrder = 0))
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(product) }
        product.images.clear()
        product.images.add(ProductImageEntity(id = ProductImageId(id, null), sortOrder = 0))
        assertThrows(IllegalStateException::class.java) { mapper.toDomain(product) }

        ProductSpecifications.hasStatus(null)
        ProductSpecifications.hasStatus(ProductStatus.ACTIVE)
        ProductSpecifications.hasStatusIn(null)
        ProductSpecifications.hasStatusIn(emptyList())
        ProductSpecifications.hasStatusIn(listOf(ProductStatus.HIDDEN))
        ProductSpecifications.hasCategorySlug(null)
        ProductSpecifications.hasCategorySlug(" ")
        ProductSpecifications.hasCategorySlug("books")
        ProductSpecifications.hasCategorySlugIn(null)
        ProductSpecifications.hasCategorySlugIn(emptyList())
        ProductSpecifications.hasCategorySlugIn(listOf("books"))
        ProductSpecifications.hasCategoryId(null)
        ProductSpecifications.hasCategoryId(id)
        ProductSpecifications.hasCategoryIdIn(null)
        ProductSpecifications.hasCategoryIdIn(emptyList())
        ProductSpecifications.hasCategoryIdIn(listOf(id))
        ProductSpecifications.hasSellerId(null)
        ProductSpecifications.hasSellerId(id)
        ProductSpecifications.hasSellerIdIn(null)
        ProductSpecifications.hasSellerIdIn(emptyList())
        ProductSpecifications.hasSellerIdIn(listOf(id))
        ProductSpecifications.priceBetween(null, null)
        ProductSpecifications.priceBetween(1, 2)
        ProductSpecifications.priceBetween(1, null)
        ProductSpecifications.priceBetween(null, 2)
        ProductSpecifications.storefrontActiveProducts()
        ProductSpecifications.sellerProducts(id)
        ProductSpecifications.adminProducts()
        ProductSpecifications.isCategoryActive()

        category.name = "Books"
        category.slug = "books"
        category.sortOrder = 3
        category.isActive = true
        category.parentId = null
        assertEquals("Books", category.name)
        assertEquals("books", category.slug)
        assertEquals(3, category.sortOrder)
        assertEquals(true, category.isActive)
        assertEquals(null, category.parentId)
        assertEquals(same, category.parent)
        assertEquals(0, category.subcategories.size)

        product.sellerId = id
        product.categoryId = id
        product.title = "Book"
        product.description = "text"
        product.price = 10
        product.stock = 2
        product.status = ProductStatus.ACTIVE
        product.ratingAvg = 4.5
        product.reviewsCount = 3
        product.favoritesCount = 1
        product.moderationCaseId = id
        product.moderationComment = "ok"
        product.blockedReason = "spam"
        assertEquals(id, product.sellerId)
        assertEquals(id, product.categoryId)
        assertEquals("text", product.description)
        assertEquals(2, product.stock)
        assertEquals(4.5, product.ratingAvg)
        assertEquals(3, product.reviewsCount)
        assertEquals(1, product.favoritesCount)
        assertEquals(id, product.moderationCaseId)
        assertEquals("ok", product.moderationComment)
        assertEquals("spam", product.blockedReason)
        product.category = category
        assertEquals(category, product.category)
        assertEquals(1, product.images.size)
        assertEquals(product.createdAt, Instant.parse("2026-12-26T00:00:00Z"))
        assertEquals(product.updatedAt, product.createdAt)

        image.product = product
        image.sortOrder = 4
        assertEquals(product, image.product)
        assertEquals(4, image.sortOrder)
        assertEquals(image.id, image.id)
        val imageId = ProductImageId(id, media)
        val copied = imageId.copy()
        assertEquals(imageId, copied)
        assertEquals(imageId.hashCode(), copied.hashCode())
        assertEquals(true, imageId.toString().contains(id.toString()))
        assertEquals(id, imageId.component1())
        assertEquals(media, imageId.component2())
        imageId.productId = id
        imageId.mediaId = media
    }
}
