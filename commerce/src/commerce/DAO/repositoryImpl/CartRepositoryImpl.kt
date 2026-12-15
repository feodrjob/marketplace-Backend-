package commerce.DAO.repositoryImpl

import commerce.DAO.mapper.CommerceRowMappers
import commerce.domain.model.CartItemModel
import commerce.domain.repository.CartRepository
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@Repository
class CartRepositoryImpl(private val jdbc: JdbcTemplate) : CartRepository {
    override fun findByBuyerId(buyerId: UUID): List<CartItemModel> =
        jdbc.query(
            "SELECT id, buyer_id, product_id, quantity, created_at, updated_at FROM commerce.cart_items WHERE buyer_id = ? ORDER BY created_at ASC, id ASC",
            CommerceRowMappers.cartItemRowMapper,
            buyerId,
        )

    override fun findItem(buyerId: UUID, productId: UUID): CartItemModel? =
        jdbc.query(
            "SELECT id, buyer_id, product_id, quantity, created_at, updated_at FROM commerce.cart_items WHERE buyer_id = ? AND product_id = ?",
            CommerceRowMappers.cartItemRowMapper,
            buyerId,
            productId,
        ).firstOrNull()

    override fun addOrIncrement(buyerId: UUID, productId: UUID, quantityDelta: Int, now: Instant) {
        val ts = Timestamp.from(now)
        jdbc.update(
            """
            INSERT INTO commerce.cart_items(id, buyer_id, product_id, quantity, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (buyer_id, product_id) DO UPDATE SET
                quantity = commerce.cart_items.quantity + EXCLUDED.quantity,
                updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            UUID.randomUUID(),
            buyerId,
            productId,
            quantityDelta,
            ts,
            ts,
        )
    }

    override fun updateQuantity(buyerId: UUID, productId: UUID, quantity: Int, now: Instant): Boolean =
        jdbc.update(
            "UPDATE commerce.cart_items SET quantity = ?, updated_at = ? WHERE buyer_id = ? AND product_id = ?",
            quantity,
            Timestamp.from(now),
            buyerId,
            productId,
        ) > 0

    override fun deleteItem(buyerId: UUID, productId: UUID): Boolean =
        jdbc.update(
            "DELETE FROM commerce.cart_items WHERE buyer_id = ? AND product_id = ?",
            buyerId,
            productId,
        ) > 0

    override fun clear(buyerId: UUID) {
        jdbc.update("DELETE FROM commerce.cart_items WHERE buyer_id = ?", buyerId)
    }
}
