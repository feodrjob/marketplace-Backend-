package catalog.domain.service

import catalog.common.enums.ProductStatus
import catalog.domain.model.AdminProductQuery
import catalog.domain.model.CatalogActor
import catalog.domain.model.CatalogRole
import catalog.domain.model.CategoryModel
import catalog.domain.model.MediaFile
import catalog.domain.model.ProductDraft
import catalog.domain.model.ProductFilterClause
import catalog.domain.model.ProductModel
import catalog.domain.model.ProductRemoval
import catalog.domain.model.SellerProductQuery
import catalog.domain.model.SellerShop
import catalog.domain.support.InMemoryCategoryRepository
import catalog.domain.support.InMemoryMediaFileLookup
import catalog.domain.support.InMemoryOrderHistoryLookup
import catalog.domain.support.InMemoryProductRepository
import catalog.domain.support.InMemorySellerShopLookup
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.InvalidProductCommandException
import catalog.exception.ManagedProductNotFoundException
import catalog.exception.ProductAccessDeniedException
import catalog.exception.ProductArchivedException
import catalog.exception.ProductStockConflictException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/**
 * Проверки кабинета продавца и модерации администратора.
 *
 * <p>Список, создание, правка, скрытие и безопасное удаление.</p>
 *
 * @since 0.0.1
 * @author lllnightlll
 * @see ProductCatalogService
 */
class ProductCatalogServiceTest {
    private lateinit var categories: InMemoryCategoryRepository
    private lateinit var products: InMemoryProductRepository
    private lateinit var sellers: InMemorySellerShopLookup
    private lateinit var media: InMemoryMediaFileLookup
    private lateinit var orders: InMemoryOrderHistoryLookup
    private lateinit var catalog: ProductCatalogService

    private val booksId = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val autoId = UUID.fromString("00000000-0000-0000-0000-000000000002")
    private val sellerId = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val otherSellerId = UUID.fromString("00000000-0000-0000-0000-000000000011")
    private val adminId = UUID.fromString("00000000-0000-0000-0000-000000000099")
    private val coverId = UUID.fromString("00000000-0000-0000-0000-000000000201")
    private val extraId = UUID.fromString("00000000-0000-0000-0000-000000000202")
    private val foreignCoverId = UUID.fromString("00000000-0000-0000-0000-000000000203")
    private val pendingId = UUID.fromString("00000000-0000-0000-0000-000000000204")
    private val seller = CatalogActor(sellerId, CatalogRole.SELLER)
    private val otherSeller = CatalogActor(otherSellerId, CatalogRole.SELLER)
    private val admin = CatalogActor(adminId, CatalogRole.ADMIN)

    @BeforeEach
    fun setUp() {
        categories = InMemoryCategoryRepository()
        products = InMemoryProductRepository()
        sellers = InMemorySellerShopLookup()
        media = InMemoryMediaFileLookup()
        orders = InMemoryOrderHistoryLookup()
        catalog = ProductCatalogService(
            categories,
            products,
            products,
            sellers,
            media,
            orders,
            Clock.fixed(Instant.parse("2026-11-19T10:00:00Z"), ZoneOffset.UTC),
        )
        categories.save(CategoryModel(booksId, null, "Книги", "books", 1, true))
        categories.save(CategoryModel(autoId, null, "Авто", "auto", 2, true))
        sellers.save(SellerShop(sellerId, "Магазин книг", null))
        sellers.save(SellerShop(otherSellerId, "Магазин авто", null))
        media.save(MediaFile(coverId, sellerId, true))
        media.save(MediaFile(extraId, sellerId, true))
        media.save(MediaFile(foreignCoverId, otherSellerId, true))
        media.save(MediaFile(pendingId, sellerId, false))
    }

    @Test
    @DisplayName("US-3.2: продавец видит только свои товары во всех статусах и фильтрует категорию")
    fun sellerSeesOwnProductsInEveryStatus() {
        val ownActive = stored("Своя книга", sellerId, booksId, ProductStatus.ACTIVE, EARLY)
        val ownHidden = stored("Скрытая", sellerId, autoId, ProductStatus.HIDDEN, MIDDLE)
        stored("Чужая", otherSellerId, booksId, ProductStatus.ARCHIVED, LATE)

        val own = catalog.listOwn(seller, SellerProductQuery.all())
        assertEquals(listOf(ownHidden.id, ownActive.id), own.map { product -> product.id })

        val books = catalog.listOwn(
            seller,
            SellerProductQuery.parse(listOf(ProductFilterClause("category", "books", false))),
        )
        assertEquals(listOf(ownActive.id), books.map { product -> product.id })
        assertThrows(ProductAccessDeniedException::class.java) {
            catalog.listOwn(admin, SellerProductQuery.all())
        }.also { exception -> assertEquals(ProductAccessDeniedException.ROLE, exception.message) }
    }

    @Test
    @DisplayName("US-3.2: админ видит всех продавцов и фильтрует статус и магазин")
    fun adminFiltersByStatusAndSeller() {
        val hidden = stored("Скрытая", sellerId, booksId, ProductStatus.HIDDEN, EARLY)
        stored("Чужая активная", otherSellerId, autoId, ProductStatus.ACTIVE, LATE)

        val selected = catalog.listAll(
            admin,
            AdminProductQuery.parse(
                listOf(
                    ProductFilterClause("status", "HIDDEN,ARCHIVED", false),
                    ProductFilterClause("sellerId", sellerId.toString(), false),
                ),
            ),
        )
        assertEquals(listOf(hidden.id), selected.map { product -> product.id })
        assertThrows(ProductAccessDeniedException::class.java) {
            catalog.listAll(seller, AdminProductQuery.all())
        }
        assertEquals(setOf(ProductStatus.ACTIVE),
            SellerProductQuery.parse(listOf(ProductFilterClause("status", "ACTIVE", false))).statuses)
    }

    @Test
    @DisplayName("US-3.3: продавец создаёт свой товар в ACTIVE, пустые поля и чужое фото отклоняются")
    fun sellerCreatesOwnActiveProduct() {
        val created = catalog.create(seller, draft("  Новая книга  ", "  Учебник  ", 30, booksId, listOf(extraId, coverId)), null)

        assertEquals(sellerId, created.sellerId)
        assertEquals("Новая книга", created.title)
        assertEquals("Учебник", created.description)
        assertEquals(30L, created.price)
        assertEquals(ProductStatus.ACTIVE, created.status)
        assertEquals(listOf(extraId, coverId), created.images.map { image -> image.mediaId })
        assertEquals(created.id, products.findById(created.id)?.id)

        assertEquals(InvalidProductCommandException.TITLE, rejected(draft("   ", null, 30, booksId, emptyList())).message)
        assertEquals(InvalidProductCommandException.PRICE, rejected(draft("Книга", null, 0, booksId, emptyList())).message)
        assertEquals(
            InvalidProductCommandException.IMAGE_ACCESS,
            rejected(draft("Книга", null, 10, booksId, listOf(foreignCoverId))).message,
        )
        assertEquals(
            InvalidProductCommandException.IMAGE_NOT_CONFIRMED,
            rejected(draft("Книга", null, 10, booksId, listOf(pendingId))).message,
        )
        assertEquals(
            InvalidProductCommandException.IMAGE,
            rejected(draft("Книга", null, 10, booksId, listOf(UUID.randomUUID()))).message,
        )
        assertEquals(
            ProductAccessDeniedException.FOREIGN_PRODUCT,
            assertThrows(ProductAccessDeniedException::class.java) {
                catalog.create(seller, draft("Книга", null, 10, booksId, emptyList()), otherSellerId)
            }.message,
        )
    }

    @Test
    @DisplayName("US-3.3: админ создаёт товар названному продавцу и правит любой, продавец чужой не правит")
    fun adminCreatesAndSellerCannotEditForeignProduct() {
        val missingSeller = assertThrows(InvalidProductCommandException::class.java) {
            catalog.create(admin, draft("Книга", null, 10, booksId, emptyList()), null)
        }
        assertEquals(InvalidProductCommandException.SELLER_REQUIRED, missingSeller.message)

        val created = catalog.create(
            admin,
            draft("Редкая книга", null, 50, autoId, listOf(foreignCoverId)),
            otherSellerId,
        )
        assertEquals(otherSellerId, created.sellerId)
        assertEquals(ProductStatus.ACTIVE, created.status)

        val updated = catalog.update(admin, created.id, draft("Новое название", null, 40, booksId, emptyList()))
        assertEquals("Новое название", updated.title)
        assertEquals(booksId, updated.categoryId)
        assertEquals(ProductStatus.ACTIVE, updated.status)
        assertTrue(updated.images.isEmpty())
        assertEquals(otherSellerId, updated.sellerId)

        val foreign = assertThrows(ProductAccessDeniedException::class.java) {
            catalog.update(seller, created.id, draft("Чужая правка", null, 10, booksId, emptyList()))
        }
        assertEquals(ProductAccessDeniedException.FOREIGN_PRODUCT, foreign.message)
        assertEquals("Новое название", products.findById(created.id)?.title)

        val missing = assertThrows(ManagedProductNotFoundException::class.java) {
            catalog.update(seller, UUID.randomUUID(), draft("Нет", null, 10, booksId, emptyList()))
        }
        assertEquals(ManagedProductNotFoundException.MESSAGE, missing.message)
    }

    @Test
    @DisplayName("US-3.4: товар скрывается и снова публикуется, архив остаётся архивом")
    fun hidesAndRejectsArchivedStatusChange() {
        val created = catalog.create(seller, draft("Книга", null, 10, booksId, emptyList()), null)

        val hidden = catalog.changeStatus(seller, created.id, ProductStatus.HIDDEN)
        assertEquals(ProductStatus.HIDDEN, hidden.status)
        val published = catalog.changeStatus(admin, created.id, ProductStatus.ACTIVE)
        assertEquals(ProductStatus.ACTIVE, published.status)

        orders.markOrdered(created.id)
        val archived = catalog.remove(seller, created.id)
        assertEquals(ProductStatus.ARCHIVED, archived.product?.status)

        val rejected = assertThrows(ProductArchivedException::class.java) {
            catalog.changeStatus(seller, created.id, ProductStatus.ACTIVE)
        }
        assertEquals(ProductArchivedException.MESSAGE, rejected.message)
        assertEquals(ProductStatus.ARCHIVED, products.findById(created.id)?.status)

        val edit = assertThrows(ProductArchivedException::class.java) {
            catalog.update(seller, created.id, draft("Правка архива", null, 20, booksId, emptyList()))
        }
        assertEquals(ProductArchivedException.EDIT, edit.message)
        val adminEdit = assertThrows(ProductArchivedException::class.java) {
            catalog.update(admin, created.id, draft("Правка админа", null, 20, booksId, emptyList()))
        }
        assertEquals(ProductArchivedException.EDIT, adminEdit.message)
        assertEquals("Книга", products.findById(created.id)?.title)
        assertEquals(10L, products.findById(created.id)?.price)
        assertEquals(ProductStatus.ARCHIVED, products.findById(created.id)?.status)
        assertThrows(InvalidProductCommandException::class.java) {
            catalog.changeStatus(seller, created.id, ProductStatus.ARCHIVED)
        }
    }

    @Test
    @DisplayName("US-3.4: товар без заказов удаляется, товар с заказами архивируется")
    fun deletesOrArchivesWhenOrdered() {
        val free = catalog.create(seller, draft("Свободная", null, 10, booksId, emptyList()), null)
        val sold = catalog.create(otherSeller, draft("Проданная", null, 15, autoId, emptyList()), null)
        orders.markOrdered(sold.id)

        val removed = catalog.remove(admin, free.id)
        assertTrue(removed.removed)
        assertNull(removed.conflict)
        assertNull(products.findById(free.id))

        val kept = catalog.remove(otherSeller, sold.id)
        assertEquals(false, kept.removed)
        assertEquals(ProductRemoval.ORDERED, kept.conflict)
        assertEquals(ProductStatus.ARCHIVED, products.findById(sold.id)?.status)

        val denied = assertThrows(ProductAccessDeniedException::class.java) {
            catalog.remove(seller, sold.id)
        }
        assertEquals(ProductAccessDeniedException.FOREIGN_PRODUCT, denied.message)
    }

    @Test
    fun enforcesStockRulesAndAutoVisibilityTransitions() {
        val zeroCreated = catalog.create(seller, draft("Арбузы 0", null, 100, booksId, emptyList(), stock = 0), null)
        assertEquals(ProductStatus.HIDDEN, zeroCreated.status)
        assertEquals(0, zeroCreated.stock)
        val publishRejected = assertThrows(ProductStockConflictException::class.java) {
            catalog.changeStatus(seller, zeroCreated.id, ProductStatus.ACTIVE)
        }
        assertEquals("Нельзя опубликовать товар с нулевым остатком", publishRejected.message)

        val editedActive = catalog.update(seller, zeroCreated.id, draft("Арбузы 5", null, 100, booksId, emptyList(), stock = 5))
        assertEquals(5, editedActive.stock)
        assertEquals(ProductStatus.ACTIVE, editedActive.status)

        val editedHidden = catalog.update(seller, zeroCreated.id, draft("Арбузы 0", null, 100, booksId, emptyList(), stock = 0))
        assertEquals(0, editedHidden.stock)
        assertEquals(ProductStatus.HIDDEN, editedHidden.status)

        val replenished = catalog.changeStock(seller, zeroCreated.id, exactStock = 100, delta = null)
        assertEquals(100, replenished.stock)
        assertEquals(ProductStatus.ACTIVE, replenished.status)

        val addedMore = catalog.changeStock(seller, zeroCreated.id, exactStock = null, delta = 50)
        assertEquals(150, addedMore.stock)
        assertEquals(ProductStatus.ACTIVE, addedMore.status)

        val soldOut = catalog.changeStock(seller, zeroCreated.id, exactStock = 0, delta = null)
        assertEquals(0, soldOut.stock)
        assertEquals(ProductStatus.HIDDEN, soldOut.status)

        assertThrows(InvalidProductCommandException::class.java) {
            catalog.changeStock(seller, zeroCreated.id, exactStock = null, delta = -1)
        }
    }

    private fun draft(
        title: String?,
        description: String?,
        price: Long,
        categoryId: UUID,
        imageIds: List<UUID>,
        stock: Int = 10,
    ): ProductDraft = ProductDraft(title, description, price, categoryId, imageIds, stock)

    private fun rejected(draft: ProductDraft): InvalidProductCommandException {
        return assertThrows(InvalidProductCommandException::class.java) {
            catalog.create(seller, draft, null)
        }
    }

    private fun stored(
        title: String,
        seller: UUID,
        categoryId: UUID,
        status: ProductStatus,
        createdAt: Instant,
    ): ProductModel {
        val product = ProductModel(
            id = UUID.randomUUID(),
            sellerId = seller,
            categoryId = categoryId,
            title = title,
            description = null,
            price = 10,
            status = status,
            images = emptyList(),
            createdAt = createdAt,
            updatedAt = createdAt,
        )
        products.save(product)
        return product
    }

    private companion object {
        val EARLY: Instant = Instant.parse("2026-11-19T10:00:00Z")
        val MIDDLE: Instant = Instant.parse("2026-11-19T12:00:00Z")
        val LATE: Instant = Instant.parse("2026-11-19T14:00:00Z")
    }
}
