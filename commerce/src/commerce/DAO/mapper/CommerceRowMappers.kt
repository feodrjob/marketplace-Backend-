package commerce.DAO.mapper

import commerce.common.enums.BonusOperationType
import commerce.common.enums.OrderStatus
import commerce.domain.model.BonusTransactionModel
import commerce.domain.model.CartItemModel
import commerce.domain.model.OrderItemModel
import commerce.domain.model.OrderModel
import commerce.domain.model.WalletModel
import org.springframework.jdbc.core.RowMapper
import java.sql.ResultSet
import java.util.UUID

object CommerceRowMappers {
    val cartItemRowMapper = RowMapper { rs: ResultSet, _ ->
        CartItemModel(
            id = rs.getObject("id", UUID::class.java),
            buyerId = rs.getObject("buyer_id", UUID::class.java),
            productId = rs.getObject("product_id", UUID::class.java),
            quantity = rs.getInt("quantity"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
            updatedAt = rs.getTimestamp("updated_at").toInstant(),
        )
    }

    val walletRowMapper = RowMapper { rs: ResultSet, _ ->
        WalletModel(
            buyerId = rs.getObject("buyer_id", UUID::class.java),
            balance = rs.getLong("balance"),
            version = rs.getLong("version"),
            updatedAt = rs.getTimestamp("updated_at").toInstant(),
        )
    }

    val bonusTransactionRowMapper = RowMapper { rs: ResultSet, _ ->
        BonusTransactionModel(
            id = rs.getObject("id", UUID::class.java),
            buyerId = rs.getObject("buyer_id", UUID::class.java),
            amount = rs.getLong("amount"),
            operationType = BonusOperationType.valueOf(rs.getString("operation_type")),
            orderId = rs.getObject("order_id", UUID::class.java),
            adminUserId = rs.getObject("admin_user_id", UUID::class.java),
            reason = rs.getString("reason"),
            idempotencyKey = rs.getString("idempotency_key"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
        )
    }

    val orderItemRowMapper = RowMapper { rs: ResultSet, _ ->
        OrderItemModel(
            id = rs.getObject("id", UUID::class.java),
            productId = rs.getObject("product_id", UUID::class.java),
            titleSnapshot = rs.getString("title_snapshot"),
            priceSnapshot = rs.getLong("price_snapshot"),
            imageMediaIdSnapshot = rs.getObject("image_media_id_snapshot", UUID::class.java),
            quantity = rs.getInt("quantity"),
            subtotal = rs.getLong("subtotal"),
        )
    }

    fun mapOrderHeader(rs: ResultSet, items: List<OrderItemModel>): OrderModel = OrderModel(
        id = rs.getObject("id", UUID::class.java),
        orderNumber = rs.getString("order_number"),
        buyerId = rs.getObject("buyer_id", UUID::class.java),
        sellerId = rs.getObject("seller_id", UUID::class.java),
        sellerNameSnapshot = rs.getString("seller_name_snapshot"),
        totalAmount = rs.getLong("total_amount"),
        status = OrderStatus.valueOf(rs.getString("status")),
        items = items,
        createdAt = rs.getTimestamp("created_at").toInstant(),
        updatedAt = rs.getTimestamp("updated_at").toInstant(),
    )
}
