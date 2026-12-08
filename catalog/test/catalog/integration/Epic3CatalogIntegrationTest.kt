package catalog.integration

import catalog.DAO.mapper.CategoryEntityMapper
import catalog.DAO.mapper.ProductEntityMapper
import catalog.DAO.repositoryImpl.CategoryModelRepositoryImpl
import catalog.DAO.repositoryImpl.ProductModelRepositoryImpl
import catalog.common.enums.ProductStatus
import catalog.domain.model.AdminProductQuery
import catalog.domain.model.CatalogActor
import catalog.domain.model.CatalogRole
import catalog.domain.model.MediaFile
import catalog.domain.model.ProductDraft
import catalog.domain.model.ProductFilterClause
import catalog.domain.model.ProductRemoval
import catalog.domain.model.SellerProductQuery
import catalog.domain.model.SellerShop
import catalog.domain.repository.ProductCatalogStore
import catalog.domain.repository.ProductRepository
import catalog.domain.service.ProductCatalogService
import catalog.domain.support.InMemoryMediaFileLookup
import catalog.domain.support.InMemoryOrderHistoryLookup
import catalog.domain.support.InMemorySellerShopLookup
import catalog.exception.InvalidCatalogQueryException
import catalog.exception.InvalidProductCommandException
import catalog.exception.ManagedProductNotFoundException
import catalog.exception.ProductAccessDeniedException
import catalog.exception.ProductArchivedException
import catalog.infrastructure.persistence.repository.DatabaseUnitTestConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/**
 * Основные сценарии эпика 3 на PostgreSQL.
 *
 * <p>
 * Список, создание, правка, скрытие и удаление проходят через [ProductCatalogService].
 * Чтение идёт штатным адаптером JPA, запись — через порт кабинета в те же таблицы.
 * HTTP кабинета ещё не подключён, поэтому запросы продавца и админа вызываются напрямую.
 * </p>
 */
@Import(
    ProductModelRepositoryImpl::class,
    ProductEntityMapper::class,
    CategoryModelRepositoryImpl::class,
    CategoryEntityMapper::class,
)
class Epic3CatalogIntegrationTest : DatabaseUnitTestConfiguration() {
    @Autowired
    private lateinit var categories: catalog.domain.repository.CategoryRepository

    @Autowired
    private lateinit var products: ProductRepository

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
        sellers = InMemorySellerShopLookup()
        media = InMemoryMediaFileLookup()
        orders = InMemoryOrderHistoryLookup()
        catalog = ProductCatalogService(
            categories,
            products,
            JdbcProductCatalogStore(jdbcTemplate),
            sellers,
            media,
            orders,
            Clock.fixed(Instant.parse("2026-11-19T10:00:00Z"), ZoneOffset.UTC),
        )
        insertCategory(booksId, "Книги", "books")
        insertCategory(autoId, "Авто", "auto")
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
        assertEquals(listOf(ownHidden, ownActive), own.map { product -> product.id })
        assertEquals(setOf(ProductStatus.HIDDEN, ProductStatus.ACTIVE), own.map { product -> product.status }.toSet())

        val books = catalog.listOwn(
            seller,
            SellerProductQuery.parse(listOf(ProductFilterClause("category", "books", false))),
        )
        assertEquals(listOf(ownActive), books.map { product -> product.id })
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
        assertEquals(listOf(hidden), selected.map { product -> product.id })
        assertThrows(ProductAccessDeniedException::class.java) {
            catalog.listAll(seller, AdminProductQuery.all())
        }
        assertThrows(InvalidCatalogQueryException::class.java) {
            SellerProductQuery.parse(listOf(ProductFilterClause("status", "ACTIVE", false)))
        }
    }

    @Test
    @DisplayName("US-3.3: продавец создаёт свой товар в ACTIVE, пустые поля и чужое фото отклоняются")
    fun sellerCreatesOwnActiveProduct() {
        val created = catalog.create(
            seller,
            draft("  Новая книга  ", "  Учебник  ", 30, booksId, listOf(extraId, coverId)),
            null,
        )

        val stored = products.findById(created.id)
        assertEquals(sellerId, stored?.sellerId)
        assertEquals("Новая книга", stored?.title)
        assertEquals("Учебник", stored?.description)
        assertEquals(30L, stored?.price)
        assertEquals(ProductStatus.ACTIVE, stored?.status)
        assertEquals(listOf(extraId, coverId), stored?.images?.map { image -> image.mediaId })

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
        assertEquals(1L, jdbcTemplate.queryForObject("SELECT count(*) FROM catalog.products", Long::class.java))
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
        assertEquals(otherSellerId, products.findById(created.id)?.sellerId)
        assertEquals(ProductStatus.ACTIVE, products.findById(created.id)?.status)

        val updated = catalog.update(admin, created.id, draft("Новое название", null, 40, booksId, emptyList()))
        val reloaded = products.findById(created.id)
        assertEquals("Новое название", reloaded?.title)
        assertEquals(booksId, reloaded?.categoryId)
        assertEquals(40L, reloaded?.price)
        assertEquals(ProductStatus.ACTIVE, reloaded?.status)
        assertEquals(otherSellerId, reloaded?.sellerId)
        assertTrue(reloaded?.images?.isEmpty() == true)
        assertEquals(updated.id, reloaded?.id)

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

        catalog.changeStatus(seller, created.id, ProductStatus.HIDDEN)
        assertEquals(ProductStatus.HIDDEN, products.findById(created.id)?.status)
        catalog.changeStatus(admin, created.id, ProductStatus.ACTIVE)
        assertEquals(ProductStatus.ACTIVE, products.findById(created.id)?.status)

        orders.markOrdered(created.id)
        val archived = catalog.remove(seller, created.id)
        assertEquals(ProductStatus.ARCHIVED, archived.product?.status)
        assertEquals(ProductRemoval.ORDERED, archived.conflict)

        val rejected = assertThrows(ProductArchivedException::class.java) {
            catalog.changeStatus(seller, created.id, ProductStatus.ACTIVE)
        }
        assertEquals(ProductArchivedException.MESSAGE, rejected.message)
        assertEquals(ProductStatus.ARCHIVED, products.findById(created.id)?.status)
        assertThrows(InvalidProductCommandException::class.java) {
            catalog.changeStatus(seller, created.id, ProductStatus.ARCHIVED)
        }
    }

    @Test
    @DisplayName("US-3.4: товар без заказов удаляется, товар с заказами архивируется")
    fun deletesOrArchivesWhenOrdered() {
        val free = catalog.create(seller, draft("Свободная", null, 10, booksId, listOf(coverId)), null)
        val sold = catalog.create(otherSeller, draft("Проданная", null, 15, autoId, emptyList()), null)
        orders.markOrdered(sold.id)

        val removed = catalog.remove(admin, free.id)
        assertTrue(removed.removed)
        assertNull(removed.conflict)
        assertNull(products.findById(free.id))
        assertEquals(0L, jdbcTemplate.queryForObject("SELECT count(*) FROM catalog.product_images", Long::class.java))

        val kept = catalog.remove(otherSeller, sold.id)
        assertEquals(false, kept.removed)
        assertEquals(ProductRemoval.ORDERED, kept.conflict)
        assertEquals(ProductStatus.ARCHIVED, products.findById(sold.id)?.status)

        val denied = assertThrows(ProductAccessDeniedException::class.java) {
            catalog.remove(seller, sold.id)
        }
        assertEquals(ProductAccessDeniedException.FOREIGN_PRODUCT, denied.message)
        assertEquals(ProductStatus.ARCHIVED, products.findById(sold.id)?.status)
    }

    private fun draft(
        title: String?,
        description: String?,
        price: Long,
        categoryId: UUID,
        imageIds: List<UUID>,
    ): ProductDraft = ProductDraft(title, description, price, categoryId, imageIds)

    private fun rejected(draft: ProductDraft): InvalidProductCommandException {
        return assertThrows(InvalidProductCommandException::class.java) {
            catalog.create(seller, draft, null)
        }
    }

    private fun insertCategory(id: UUID, name: String, slug: String) {
        jdbcTemplate.update(
            "INSERT INTO catalog.categories (id, name, slug, sort_order, is_active) VALUES (?, ?, ?, ?, ?)",
            id,
            name,
            slug,
            1,
            true,
        )
    }

    private fun stored(
        title: String,
        seller: UUID,
        categoryId: UUID,
        status: ProductStatus,
        createdAt: Instant,
    ): UUID {
        val id = UUID.randomUUID()
        val timestamp = Timestamp.from(createdAt)
        jdbcTemplate.update(
            """
            INSERT INTO catalog.products
                (id, seller_id, category_id, title, price, status, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            id,
            seller,
            categoryId,
            title,
            10L,
            status.name,
            timestamp,
            timestamp,
        )
        return id
    }

    private class JdbcProductCatalogStore(
        private val jdbc: JdbcTemplate,
    ) : ProductCatalogStore {
        override fun save(product: catalog.domain.model.ProductModel) {
            val updated = jdbc.update(
                """
                UPDATE catalog.products
                SET seller_id = ?, category_id = ?, title = ?, description = ?, price = ?, status = ?
                WHERE id = ?
                """.trimIndent(),
                product.sellerId,
                product.categoryId,
                product.title,
                product.description,
                product.price,
                product.status.name,
                product.id,
            )
            if (updated == 0) {
                jdbc.update(
                    """
                    INSERT INTO catalog.products
                        (id, seller_id, category_id, title, description, price, status, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                    product.id,
                    product.sellerId,
                    product.categoryId,
                    product.title,
                    product.description,
                    product.price,
                    product.status.name,
                    Timestamp.from(product.createdAt),
                    Timestamp.from(product.updatedAt),
                )
            }
            jdbc.update("DELETE FROM catalog.product_images WHERE product_id = ?", product.id)
            product.images.forEach { image ->
                jdbc.update(
                    "INSERT INTO catalog.product_images (product_id, media_id, sort_order) VALUES (?, ?, ?)",
                    product.id,
                    image.mediaId,
                    image.sortOrder,
                )
            }
        }

        override fun delete(id: UUID) {
            jdbc.update("DELETE FROM catalog.products WHERE id = ?", id)
        }
    }

    private companion object {
        val EARLY: Instant = Instant.parse("2026-11-19T08:00:00Z")
        val MIDDLE: Instant = Instant.parse("2026-11-19T12:00:00Z")
        val LATE: Instant = Instant.parse("2026-11-19T14:00:00Z")
    }
}
