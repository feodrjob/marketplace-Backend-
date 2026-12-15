package commerce.DAO.repositoryImpl

import commerce.DAO.mapper.CommerceRowMappers
import commerce.common.enums.OrderStatus
import commerce.domain.model.AdminOrderQuery
import commerce.domain.model.BuyerOrderQuery
import commerce.domain.model.OrderItemModel
import commerce.domain.model.OrderModel
import commerce.domain.model.OrderPage
import commerce.domain.model.OrderSort
import commerce.domain.model.SellerOrderQuery
import commerce.domain.model.SellerOrderStats
import commerce.domain.repository.OrderRepository
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.sql.Types
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

@Repository
class OrderRepositoryImpl(
    private val jdbc: JdbcTemplate,
    private val namedJdbc: NamedParameterJdbcTemplate,
) : OrderRepository {
    override fun nextOrderNumber(now: Instant): String {
        val seq = jdbc.queryForObject("SELECT nextval('commerce.order_number_seq')", Long::class.java)!!
        val date = DATE_FORMAT.format(now.atOffset(ZoneOffset.UTC))
        return "ORD-$date-${seq.toString().padStart(6, '0')}"
    }

    override fun saveAll(orders: List<OrderModel>) {
        for (order in orders) {
            val orderParams = MapSqlParameterSource()
                .addValue("id", order.id)
                .addValue("orderNumber", order.orderNumber)
                .addValue("buyerId", order.buyerId)
                .addValue("sellerId", order.sellerId)
                .addValue("sellerNameSnapshot", order.sellerNameSnapshot, Types.VARCHAR)
                .addValue("totalAmount", order.totalAmount)
                .addValue("status", order.status.name)
                .addValue("createdAt", Timestamp.from(order.createdAt))
                .addValue("updatedAt", Timestamp.from(order.updatedAt))

            namedJdbc.update(
                """
                INSERT INTO commerce.orders(
                    id, order_number, buyer_id, seller_id, seller_name_snapshot, total_amount, status, created_at, updated_at
                ) VALUES (
                    :id, :orderNumber, :buyerId, :sellerId, :sellerNameSnapshot, :totalAmount, :status, :createdAt, :updatedAt
                )
                """.trimIndent(),
                orderParams,
            )

            for (item in order.items) {
                val itemParams = MapSqlParameterSource()
                    .addValue("id", item.id)
                    .addValue("orderId", order.id)
                    .addValue("productId", item.productId)
                    .addValue("titleSnapshot", item.titleSnapshot)
                    .addValue("priceSnapshot", item.priceSnapshot)
                    .addValue("imageMediaIdSnapshot", item.imageMediaIdSnapshot, Types.OTHER)
                    .addValue("quantity", item.quantity)
                    .addValue("subtotal", item.subtotal)

                namedJdbc.update(
                    """
                    INSERT INTO commerce.order_items(
                        id, order_id, product_id, title_snapshot, price_snapshot, image_media_id_snapshot, quantity, subtotal
                    ) VALUES (
                        :id, :orderId, :productId, :titleSnapshot, :priceSnapshot, :imageMediaIdSnapshot, :quantity, :subtotal
                    )
                    """.trimIndent(),
                    itemParams,
                )
            }
        }
    }

    override fun findById(id: UUID): OrderModel? = loadSingleOrder(id, forUpdate = false)

    override fun findByIdForUpdate(id: UUID): OrderModel? = loadSingleOrder(id, forUpdate = true)

    override fun updateStatus(id: UUID, newStatus: OrderStatus, now: Instant): OrderModel {
        jdbc.update(
            "UPDATE commerce.orders SET status = ?, updated_at = ? WHERE id = ?",
            newStatus.name,
            Timestamp.from(now),
            id,
        )
        return findById(id)!!
    }

    override fun findBuyerOrders(buyerId: UUID, query: BuyerOrderQuery): OrderPage {
        val params = MapSqlParameterSource().addValue("buyerId", buyerId)
        val where = StringBuilder("WHERE o.buyer_id = :buyerId")
        if (query.statuses.isNotEmpty()) {
            where.append(" AND o.status IN (:statuses)")
            params.addValue("statuses", query.statuses.map { it.name })
        }
        val trimmedQ = query.q?.trim().orEmpty()
        if (trimmedQ.isNotEmpty()) {
            val escaped = escapeLike(trimmedQ)
            params.addValue("qPattern", "%$escaped%")
            where.append(
                " AND (o.order_number ILIKE :qPattern ESCAPE '\\' " +
                    "OR EXISTS (SELECT 1 FROM commerce.order_items oi WHERE oi.order_id = o.id AND oi.title_snapshot ILIKE :qPattern ESCAPE '\\'))",
            )
        }
        return queryOrderPage(where.toString(), params, query.sort, query.page, query.size)
    }

    override fun findSellerOrders(sellerId: UUID, query: SellerOrderQuery): OrderPage {
        val params = MapSqlParameterSource().addValue("sellerId", sellerId)
        val where = StringBuilder("WHERE o.seller_id = :sellerId")
        if (query.statuses.isNotEmpty()) {
            where.append(" AND o.status IN (:statuses)")
            params.addValue("statuses", query.statuses.map { it.name })
        }
        return queryOrderPage(where.toString(), params, query.sort, query.page, query.size)
    }

    override fun findAdminOrders(query: AdminOrderQuery): OrderPage {
        val params = MapSqlParameterSource()
        val clauses = mutableListOf<String>()
        if (query.sellerIds.isNotEmpty()) {
            clauses.add("o.seller_id IN (:sellerIds)")
            params.addValue("sellerIds", query.sellerIds)
        }
        if (query.buyerIds.isNotEmpty()) {
            clauses.add("o.buyer_id IN (:buyerIds)")
            params.addValue("buyerIds", query.buyerIds)
        }
        if (query.statuses.isNotEmpty()) {
            clauses.add("o.status IN (:statuses)")
            params.addValue("statuses", query.statuses.map { it.name })
        }
        if (query.createdFrom != null) {
            clauses.add("o.created_at >= :createdFrom")
            params.addValue("createdFrom", Timestamp.from(query.createdFrom))
        }
        if (query.createdTo != null) {
            clauses.add("o.created_at <= :createdTo")
            params.addValue("createdTo", Timestamp.from(query.createdTo))
        }
        val where = if (clauses.isEmpty()) "" else "WHERE ${clauses.joinToString(" AND ")}"
        return queryOrderPage(where, params, query.sort, query.page, query.size)
    }

    override fun getSellerStats(sellerId: UUID): SellerOrderStats =
        jdbc.queryForObject(
            """
            SELECT
                COUNT(*) FILTER (WHERE status = 'COMPLETED') AS completed_orders,
                COALESCE(SUM(total_amount) FILTER (WHERE status = 'COMPLETED'), 0) AS earned_amount,
                COUNT(*) FILTER (WHERE status IN ('PAID', 'IN_PROGRESS')) AS active_orders
            FROM commerce.orders
            WHERE seller_id = ?
            """.trimIndent(),
            { rs, _ ->
                SellerOrderStats(
                    completedOrders = rs.getLong("completed_orders"),
                    earnedAmount = rs.getLong("earned_amount"),
                    activeOrders = rs.getLong("active_orders"),
                )
            },
            sellerId,
        )

    override fun existsByProductId(productId: UUID): Boolean =
        jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM commerce.order_items WHERE product_id = ?)",
            Boolean::class.java,
            productId,
        ) == true

    private fun loadSingleOrder(id: UUID, forUpdate: Boolean): OrderModel? {
        val lockClause = if (forUpdate) " FOR UPDATE" else ""
        val items = jdbc.query(
            "SELECT id, product_id, title_snapshot, price_snapshot, image_media_id_snapshot, quantity, subtotal FROM commerce.order_items WHERE order_id = ? ORDER BY id ASC",
            CommerceRowMappers.orderItemRowMapper,
            id,
        )
        return jdbc.query(
            "SELECT id, order_number, buyer_id, seller_id, seller_name_snapshot, total_amount, status, created_at, updated_at FROM commerce.orders WHERE id = ?$lockClause",
            { rs, _ -> CommerceRowMappers.mapOrderHeader(rs, items) },
            id,
        ).firstOrNull()
    }

    private fun queryOrderPage(
        whereClause: String,
        params: MapSqlParameterSource,
        sort: OrderSort,
        page: Int,
        size: Int,
    ): OrderPage {
        val total = namedJdbc.queryForObject(
            "SELECT COUNT(*) FROM commerce.orders o $whereClause",
            params,
            Long::class.java,
        ) ?: 0L

        if (total == 0L) {
            return OrderPage(items = emptyList(), page = page, size = size, total = 0L)
        }

        val orderBy = when (sort) {
            OrderSort.CREATED_AT_DESC -> "o.created_at DESC, o.id ASC"
            OrderSort.CREATED_AT_ASC -> "o.created_at ASC, o.id ASC"
            OrderSort.TOTAL_AMOUNT_DESC -> "o.total_amount DESC, o.id ASC"
            OrderSort.TOTAL_AMOUNT_ASC -> "o.total_amount ASC, o.id ASC"
        }
        params.addValue("limit", size)
        params.addValue("offset", page.toLong() * size)

        val headers = namedJdbc.query(
            """
            SELECT o.id, o.order_number, o.buyer_id, o.seller_id, o.seller_name_snapshot,
                   o.total_amount, o.status, o.created_at, o.updated_at
            FROM commerce.orders o
            $whereClause
            ORDER BY $orderBy
            LIMIT :limit OFFSET :offset
            """.trimIndent(),
            params,
        ) { rs, _ ->
            OrderHeaderRow(
                id = rs.getObject("id", UUID::class.java),
                orderNumber = rs.getString("order_number"),
                buyerId = rs.getObject("buyer_id", UUID::class.java),
                sellerId = rs.getObject("seller_id", UUID::class.java),
                sellerNameSnapshot = rs.getString("seller_name_snapshot"),
                totalAmount = rs.getLong("total_amount"),
                status = OrderStatus.valueOf(rs.getString("status")),
                createdAt = rs.getTimestamp("created_at").toInstant(),
                updatedAt = rs.getTimestamp("updated_at").toInstant(),
            )
        }

        if (headers.isEmpty()) {
            return OrderPage(items = emptyList(), page = page, size = size, total = total)
        }

        val itemsByOrder = loadItemsByOrderIds(headers.map { it.id })
        val models = headers.map { header ->
            OrderModel(
                id = header.id,
                orderNumber = header.orderNumber,
                buyerId = header.buyerId,
                sellerId = header.sellerId,
                sellerNameSnapshot = header.sellerNameSnapshot,
                totalAmount = header.totalAmount,
                status = header.status,
                items = itemsByOrder[header.id].orEmpty(),
                createdAt = header.createdAt,
                updatedAt = header.updatedAt,
            )
        }
        return OrderPage(items = models, page = page, size = size, total = total)
    }

    private fun loadItemsByOrderIds(orderIds: List<UUID>): Map<UUID, List<OrderItemModel>> {
        val grouped = LinkedHashMap<UUID, MutableList<OrderItemModel>>()
        namedJdbc.query(
            """
            SELECT id, order_id, product_id, title_snapshot, price_snapshot, image_media_id_snapshot, quantity, subtotal
            FROM commerce.order_items
            WHERE order_id IN (:orderIds)
            ORDER BY id ASC
            """.trimIndent(),
            MapSqlParameterSource("orderIds", orderIds),
        ) { rs ->
            val orderId = rs.getObject("order_id", UUID::class.java)
            val item = CommerceRowMappers.orderItemRowMapper.mapRow(rs, 0)
            grouped.getOrPut(orderId) { mutableListOf() }.add(item)
        }
        return grouped
    }

    private fun escapeLike(value: String): String =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private data class OrderHeaderRow(
        val id: UUID,
        val orderNumber: String,
        val buyerId: UUID,
        val sellerId: UUID,
        val sellerNameSnapshot: String?,
        val totalAmount: Long,
        val status: OrderStatus,
        val createdAt: Instant,
        val updatedAt: Instant,
    )

    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd")
    }
}
