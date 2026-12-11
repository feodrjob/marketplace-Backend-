package catalog.domain.service

import catalog.common.enums.ProductStatus
import catalog.domain.model.AdminProductQuery
import catalog.domain.model.CatalogActor
import catalog.domain.model.CatalogRole
import catalog.domain.model.MediaFile
import catalog.domain.model.ProductDraft
import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductModel
import catalog.domain.model.ProductRemoval
import catalog.domain.model.SellerProductQuery
import catalog.domain.model.TextValues
import catalog.domain.repository.CategoryRepository
import catalog.domain.repository.MediaFileLookup
import catalog.domain.repository.OrderHistoryLookup
import catalog.domain.repository.ProductCatalogStore
import catalog.domain.repository.ProductRepository
import catalog.domain.repository.SellerShopLookup
import catalog.exception.InvalidProductCommandException
import catalog.exception.ManagedProductNotFoundException
import catalog.exception.ProductAccessDeniedException
import catalog.exception.ProductArchivedException
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * Ассортимент продавца и модерация администратора.
 *
 * <p>
 * Продавец видит и меняет только свои товары. Админ работает с любым продавцом
 * и при создании обязан назвать его явно. Новый товар публикуется сразу.
 * Архив обратно в витрину не возвращается. Товар с заказами не стирается, а архивируется.
 * </p>
 *
 * @param categories категории каталога
 * @param products чтение товаров всех статусов
 * @param storedProducts запись и удаление товаров кабинета
 * @param sellers проверка, что аккаунт продавца существует
 * @param media файлы, которые можно прикрепить
 * @param orders признак, что товар уже покупали
 * @param clock источник времени создания и правки
 * @since 0.0.1
 * @author lllnightlll
 * @see ProductModel
 */
class ProductCatalogService(
    private val categories: CategoryRepository,
    private val products: ProductRepository,
    private val storedProducts: ProductCatalogStore,
    private val sellers: SellerShopLookup,
    private val media: MediaFileLookup,
    private val orders: OrderHistoryLookup,
    private val clock: Clock = Clock.systemUTC(),
) {
    // Возвращает товары магазина вызывающего продавца.
    fun listOwn(actor: CatalogActor, query: SellerProductQuery): List<ProductModel> {
        requireRole(actor, CatalogRole.SELLER)
        return select(query.categoryIds, query.categorySlugs)
            .filter { product -> product.sellerId == actor.accountId }
            .filter { product -> query.statuses.isEmpty() || product.status in query.statuses }
    }

    // Возвращает товары всех продавцов.
    fun listAll(actor: CatalogActor, query: AdminProductQuery): List<ProductModel> {
        requireRole(actor, CatalogRole.ADMIN)
        return select(query.categoryIds, query.categorySlugs)
            .filter { product -> query.sellerIds.isEmpty() || product.sellerId in query.sellerIds }
            .filter { product -> query.statuses.isEmpty() || product.status in query.statuses }
    }

    /**
     * Создаёт товар и сразу публикует его.
     * @throws ProductAccessDeniedException если продавец создаёт товар на чужой аккаунт
     * @throws InvalidProductCommandException если поля, продавец или фото нельзя принять
     */
    fun create(actor: CatalogActor, draft: ProductDraft, sellerId: UUID?): ProductModel {
        val ownerId = ownerForCreate(actor, sellerId)
        val productId = UUID.randomUUID()
        val now = clock.instant()
        val product = checked(productId, ownerId, draft, ProductStatus.ACTIVE, now, now, actor)
        storedProducts.save(product)
        return product
    }

    /**
     * Полностью заменяет поля своего или, для администратора, любого товара.
     * @throws ManagedProductNotFoundException если товара нет
     * @throws ProductAccessDeniedException если продавец правит чужой товар
     * @throws ProductArchivedException если товар уже архивный
     * @throws InvalidProductCommandException если поля или фото нельзя принять
     */
    fun update(actor: CatalogActor, productId: UUID, draft: ProductDraft): ProductModel {
        val current = requireManaged(actor, productId)
        if (current.status == ProductStatus.ARCHIVED) {
            throw ProductArchivedException(ProductArchivedException.EDIT)
        }
        val product = checked(
            productId,
            current.sellerId,
            draft,
            current.status,
            current.createdAt,
            clock.instant(),
            actor,
        )
        storedProducts.save(product)
        return product
    }

    /**
     * Скрывает товар или возвращает его на витрину.
     * @throws ProductArchivedException если товар уже архивный
     * @throws InvalidProductCommandException если запрошен другой статус
     * @throws ManagedProductNotFoundException если товара нет
     * @throws ProductAccessDeniedException если продавец меняет чужой товар
     */
    fun changeStatus(actor: CatalogActor, productId: UUID, status: ProductStatus): ProductModel {
        if (status != ProductStatus.ACTIVE && status != ProductStatus.HIDDEN) {
            throw InvalidProductCommandException(InvalidProductCommandException.STATUS)
        }
        val current = requireManaged(actor, productId)
        if (current.status == ProductStatus.ARCHIVED) {
            throw ProductArchivedException()
        }
        if (current.status == status) {
            return current
        }
        val updated = copy(current, status = status, updatedAt = clock.instant())
        storedProducts.save(updated)
        return updated
    }

    /**
     * Удаляет товар или архивирует его, если он уже был в заказах.
     * @throws ManagedProductNotFoundException если товара нет
     * @throws ProductAccessDeniedException если продавец удаляет чужой товар
     */
    fun remove(actor: CatalogActor, productId: UUID): ProductRemoval {
        val current = requireManaged(actor, productId)
        if (orders.hasOrders(productId)) {
            val archived = copy(current, status = ProductStatus.ARCHIVED, updatedAt = clock.instant())
            storedProducts.save(archived)
            return ProductRemoval.archived(archived)
        }
        storedProducts.delete(productId)
        return ProductRemoval.deleted(productId)
    }

    private fun select(categoryIds: Set<UUID>, categorySlugs: Set<String>): List<ProductModel> {
        val slugByCategory = categories.findAll().associate { category -> category.id to category.slug }
        return products.findAll()
            .filter { product -> matchesCategory(product, categoryIds, categorySlugs, slugByCategory) }
            .sortedWith(PRODUCT_ORDER)
    }

    private fun matchesCategory(
        product: ProductModel,
        categoryIds: Set<UUID>,
        categorySlugs: Set<String>,
        slugByCategory: Map<UUID, String>,
    ): Boolean {
        if (categoryIds.isNotEmpty() && product.categoryId !in categoryIds) {
            return false
        }
        if (categorySlugs.isEmpty()) {
            return true
        }
        return slugByCategory[product.categoryId] in categorySlugs
    }

    private fun ownerForCreate(actor: CatalogActor, sellerId: UUID?): UUID {
        if (actor.isAdmin()) {
            return sellerId ?: throw InvalidProductCommandException(InvalidProductCommandException.SELLER_REQUIRED)
        }
        requireRole(actor, CatalogRole.SELLER)
        if (sellerId != null && sellerId != actor.accountId) {
            throw ProductAccessDeniedException()
        }
        return actor.accountId
    }

    private fun checked(
        productId: UUID,
        sellerId: UUID,
        draft: ProductDraft,
        status: ProductStatus,
        createdAt: Instant,
        updatedAt: Instant,
        actor: CatalogActor,
    ): ProductModel {
        requireSeller(sellerId)
        requireCategory(draft.categoryId)
        requirePrice(draft.price)
        requireTitle(draft.title)
        return ProductModel(
            id = productId,
            sellerId = sellerId,
            categoryId = draft.categoryId,
            title = draft.title,
            description = draft.description,
            price = draft.price,
            status = status,
            images = images(productId, actor, draft.imageIds),
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }

    private fun requireManaged(actor: CatalogActor, productId: UUID): ProductModel {
        val product = products.findById(productId) ?: throw ManagedProductNotFoundException()
        if (!actor.isAdmin() && actor.role != CatalogRole.SELLER) {
            throw ProductAccessDeniedException(ProductAccessDeniedException.ROLE)
        }
        if (!actor.isAdmin() && product.sellerId != actor.accountId) {
            throw ProductAccessDeniedException()
        }
        return product
    }

    private fun requireRole(actor: CatalogActor, role: CatalogRole) {
        if (actor.role != role) {
            throw ProductAccessDeniedException(ProductAccessDeniedException.ROLE)
        }
    }

    private fun requireSeller(sellerId: UUID) {
        if (sellers.findBySellerId(sellerId) == null) {
            throw InvalidProductCommandException(InvalidProductCommandException.SELLER)
        }
    }

    private fun requireCategory(categoryId: UUID) {
        if (categories.findById(categoryId) == null) {
            throw InvalidProductCommandException(InvalidProductCommandException.CATEGORY)
        }
    }

    private fun requirePrice(price: Long) {
        if (price <= 0L) {
            throw InvalidProductCommandException(InvalidProductCommandException.PRICE)
        }
    }

    private fun requireTitle(title: String?) {
        val normalized = TextValues.trimToNull(title)
            ?: throw InvalidProductCommandException(InvalidProductCommandException.TITLE)
        if (normalized.length > ProductModel.TITLE_MAX_LENGTH) {
            throw InvalidProductCommandException("Title is longer than ${ProductModel.TITLE_MAX_LENGTH}")
        }
    }

    private fun images(productId: UUID, actor: CatalogActor, mediaIds: List<UUID>): List<ProductImageRef> {
        if (mediaIds.size != mediaIds.toSet().size) {
            throw InvalidProductCommandException(InvalidProductCommandException.IMAGE_DUPLICATE)
        }
        if (mediaIds.isEmpty()) {
            return emptyList()
        }
        val files = media.findByIds(mediaIds).associateBy { file -> file.id }
        return mediaIds.mapIndexed { index, mediaId ->
            val file = files[mediaId] ?: throw InvalidProductCommandException(InvalidProductCommandException.IMAGE)
            if (!file.confirmed) {
                throw InvalidProductCommandException(InvalidProductCommandException.IMAGE_NOT_CONFIRMED)
            }
            requireImageAccess(actor, file)
            ProductImageRef(productId, mediaId, index)
        }
    }

    private fun requireImageAccess(actor: CatalogActor, file: MediaFile) {
        if (!actor.isAdmin() && file.ownerId != actor.accountId) {
            throw InvalidProductCommandException(InvalidProductCommandException.IMAGE_ACCESS)
        }
    }

    private fun copy(
        product: ProductModel,
        status: ProductStatus = product.status,
        updatedAt: Instant = product.updatedAt,
    ): ProductModel {
        return ProductModel(
            id = product.id,
            sellerId = product.sellerId,
            categoryId = product.categoryId,
            title = product.title,
            description = product.description,
            price = product.price,
            status = status,
            images = product.images,
            createdAt = product.createdAt,
            updatedAt = updatedAt,
        )
    }

    private companion object {
        val PRODUCT_ORDER: Comparator<ProductModel> =
            compareByDescending<ProductModel> { product -> product.createdAt }.thenBy { product -> product.id }
    }
}
