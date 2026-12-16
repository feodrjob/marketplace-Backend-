package catalog.DAO.repositoryImpl

import catalog.common.enums.ProductStatus
import catalog.domain.model.ProductImageRef
import catalog.domain.model.ProductModel
import catalog.domain.model.StockReservationResult
import catalog.domain.repository.ProductCatalogStore
import catalog.exception.InvalidProductCommandException
import catalog.exception.ManagedProductNotFoundException
import catalog.exception.ProductArchivedException
import catalog.exception.ProductStockConflictException
import catalog.infrastructure.search.ProductIndexEvent
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** Записывает товары, остатки и ссылки на изображения в одной транзакции и публикует события индексации. */
@Repository
class ProductCatalogStoreImpl(
    private val jdbc: JdbcTemplate,
    private val namedJdbc: NamedParameterJdbcTemplate,
    private val events: ApplicationEventPublisher,
) : ProductCatalogStore {

    @Transactional
    override fun save(product: ProductModel) {
        jdbc.update(
            """INSERT INTO catalog.products(id,seller_id,category_id,title,description,price,stock,status,created_at,updated_at)
            VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET category_id=EXCLUDED.category_id,
            title=EXCLUDED.title,description=EXCLUDED.description,price=EXCLUDED.price,stock=EXCLUDED.stock,
            status=EXCLUDED.status,updated_at=EXCLUDED.updated_at""",
            product.id, product.sellerId, product.categoryId, product.title, product.description,
            product.price, product.stock, product.status.name, Timestamp.from(product.createdAt), Timestamp.from(product.updatedAt),
        )
        jdbc.update("DELETE FROM catalog.product_images WHERE product_id=?", product.id)
        product.images.forEach { image ->
            jdbc.update(
                "INSERT INTO catalog.product_images(product_id,media_id,sort_order) VALUES (?,?,?)",
                product.id, image.mediaId, image.sortOrder,
            )
        }
        publishSaved(product.id, product.sellerId, product.categoryId, product.status, product.title, product.description, product.price, product.stock, product.createdAt)
    }

    @Transactional
    override fun delete(id: UUID) {
        jdbc.update("DELETE FROM catalog.products WHERE id=?", id)
        events.publishEvent(ProductIndexEvent.Deleted(id))
    }

    @Transactional
    override fun updateStock(productId: UUID, exactStock: Int?, delta: Int?, now: Instant): ProductModel {
        val locked = lockProducts(listOf(productId))[productId] ?: throw ManagedProductNotFoundException()
        if (locked.status == ProductStatus.ARCHIVED) {
            throw ProductArchivedException()
        }
        val newStock = exactStock ?: try {
            Math.addExact(locked.stock, delta ?: 0)
        } catch (_: ArithmeticException) {
            throw InvalidProductCommandException(InvalidProductCommandException.STOCK)
        }
        if (newStock < ProductModel.MIN_STOCK) {
            throw InvalidProductCommandException(InvalidProductCommandException.STOCK)
        }
        val newStatus = resolveStatusAfterStockChange(locked.status, locked.stock, newStock)
        persistStockAndStatus(locked, newStock, newStatus, now)
        val images = loadImages(listOf(productId))[productId].orEmpty()
        return ProductModel(
            id = locked.id,
            sellerId = locked.sellerId,
            categoryId = locked.categoryId,
            title = locked.title,
            description = locked.description,
            price = locked.price,
            status = newStatus,
            stock = newStock,
            images = images,
            createdAt = locked.createdAt,
            updatedAt = now,
        )
    }

    @Transactional
    override fun reserveStock(
        items: Map<UUID, Int>,
        visibleCategoryIds: Set<UUID>,
        now: Instant,
    ): List<StockReservationResult> {
        if (items.isEmpty()) return emptyList()
        val lockedById = lockProducts(items.keys)
        val results = ArrayList<StockReservationResult>(items.size)
        for ((productId, requestedQty) in items) {
            val row = lockedById[productId]
                ?: throw ProductStockConflictException("Товар $productId не найден в каталоге")
            if (row.status != ProductStatus.ACTIVE || row.categoryId !in visibleCategoryIds) {
                throw ProductStockConflictException("Товар '${row.title}' недоступен для покупки")
            }
            if (row.stock < requestedQty) {
                throw ProductStockConflictException(
                    "Недостаточно товара '${row.title}' на складе: доступно ${row.stock}, запрошено $requestedQty",
                )
            }
            val remaining = row.stock - requestedQty
            val nextStatus = if (remaining == 0) ProductStatus.HIDDEN else ProductStatus.ACTIVE
            persistStockAndStatus(row, remaining, nextStatus, now)
            results.add(StockReservationResult(productId, remaining, nextStatus))
        }
        return results
    }

    @Transactional
    override fun releaseStock(items: Map<UUID, Int>, now: Instant) {
        if (items.isEmpty()) return
        val lockedById = lockProducts(items.keys)
        for ((productId, releasedQty) in items) {
            val row = lockedById[productId] ?: continue
            val newStock = try {
                Math.addExact(row.stock, releasedQty)
            } catch (_: ArithmeticException) {
                Int.MAX_VALUE
            }
            val nextStatus = if (row.status == ProductStatus.HIDDEN && row.stock == 0 && newStock > 0) {
                ProductStatus.ACTIVE
            } else {
                row.status
            }
            persistStockAndStatus(row, newStock, nextStatus, now)
        }
    }

    private fun resolveStatusAfterStockChange(
        currentStatus: ProductStatus,
        oldStock: Int,
        newStock: Int,
    ): ProductStatus = when {
        newStock == 0 && currentStatus == ProductStatus.ACTIVE -> ProductStatus.HIDDEN
        oldStock == 0 && newStock > 0 && currentStatus == ProductStatus.HIDDEN -> ProductStatus.ACTIVE
        else -> currentStatus
    }

    private fun persistStockAndStatus(
        row: LockedProductRow,
        newStock: Int,
        newStatus: ProductStatus,
        now: Instant,
    ) {
        jdbc.update(
            "UPDATE catalog.products SET stock = ?, status = ?, updated_at = ? WHERE id = ?",
            newStock,
            newStatus.name,
            Timestamp.from(now),
            row.id,
        )
        publishSaved(row.id, row.sellerId, row.categoryId, newStatus, row.title, row.description, row.price, newStock, row.createdAt)
    }

    private fun lockProducts(ids: Collection<UUID>): Map<UUID, LockedProductRow> {
        val sortedIds = ids.distinct().sorted()
        if (sortedIds.isEmpty()) return emptyMap()
        val params = MapSqlParameterSource("ids", sortedIds)
        return namedJdbc.query(
            """
            SELECT id, seller_id, category_id, title, description, price, stock, status, created_at
            FROM catalog.products
            WHERE id IN (:ids)
            ORDER BY id
            FOR UPDATE
            """.trimIndent(),
            params,
        ) { rs, _ ->
            LockedProductRow(
                id = rs.getObject("id", UUID::class.java),
                sellerId = rs.getObject("seller_id", UUID::class.java),
                categoryId = rs.getObject("category_id", UUID::class.java),
                title = rs.getString("title"),
                description = rs.getString("description"),
                price = rs.getLong("price"),
                stock = rs.getInt("stock"),
                status = ProductStatus.valueOf(rs.getString("status")),
                createdAt = rs.getTimestamp("created_at").toInstant(),
            )
        }.associateBy { it.id }
    }

    private fun loadImages(ids: Collection<UUID>): Map<UUID, List<ProductImageRef>> {
        val sortedIds = ids.distinct().sorted()
        if (sortedIds.isEmpty()) return emptyMap()
        val params = MapSqlParameterSource("ids", sortedIds)
        val grouped = linkedMapOf<UUID, MutableList<ProductImageRef>>()
        namedJdbc.query(
            "SELECT product_id, media_id, sort_order FROM catalog.product_images WHERE product_id IN (:ids) ORDER BY sort_order ASC, media_id ASC",
            params,
        ) { rs ->
            val productId = rs.getObject("product_id", UUID::class.java)
            grouped.getOrPut(productId) { mutableListOf() }.add(
                ProductImageRef(
                    productId = productId,
                    mediaId = rs.getObject("media_id", UUID::class.java),
                    sortOrder = rs.getInt("sort_order"),
                ),
            )
        }
        return grouped
    }

    private fun publishSaved(
        id: UUID,
        sellerId: UUID,
        categoryId: UUID,
        status: ProductStatus,
        title: String,
        description: String?,
        price: Long,
        stock: Int,
        createdAt: Instant,
    ) {
        events.publishEvent(ProductIndexEvent.Saved(id, sellerId, categoryId, status, title, description, price, stock, createdAt))
    }

    private data class LockedProductRow(
        val id: UUID,
        val sellerId: UUID,
        val categoryId: UUID,
        val title: String,
        val description: String?,
        val price: Long,
        val stock: Int,
        val status: ProductStatus,
        val createdAt: Instant,
    )
}
