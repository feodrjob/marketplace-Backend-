package commerce.DAO.repositoryImpl

import commerce.DAO.mapper.CommerceRowMappers
import commerce.domain.model.BonusTransactionModel
import commerce.domain.model.BonusTransactionPage
import commerce.domain.model.BonusTransactionQuery
import commerce.domain.repository.BonusTransactionRepository
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.sql.Types
import java.util.UUID

@Repository
class BonusTransactionRepositoryImpl(
    private val jdbc: NamedParameterJdbcTemplate,
) : BonusTransactionRepository {
    override fun save(transaction: BonusTransactionModel): BonusTransactionModel {
        val params = MapSqlParameterSource()
            .addValue("id", transaction.id)
            .addValue("buyerId", transaction.buyerId)
            .addValue("amount", transaction.amount)
            .addValue("operationType", transaction.operationType.name)
            .addValue("orderId", transaction.orderId, Types.OTHER)
            .addValue("adminUserId", transaction.adminUserId, Types.OTHER)
            .addValue("reason", transaction.reason)
            .addValue("idempotencyKey", transaction.idempotencyKey, Types.VARCHAR)
            .addValue("createdAt", Timestamp.from(transaction.createdAt))

        jdbc.update(
            """
            INSERT INTO commerce.bonus_transactions(
                id, buyer_id, amount, operation_type, order_id, admin_user_id, reason, idempotency_key, created_at
            ) VALUES (
                :id, :buyerId, :amount, :operationType, :orderId, :adminUserId, :reason, :idempotencyKey, :createdAt
            )
            """.trimIndent(),
            params,
        )
        return transaction
    }

    override fun findByBuyerId(buyerId: UUID, query: BonusTransactionQuery): BonusTransactionPage {
        val params = MapSqlParameterSource()
            .addValue("buyerId", buyerId)
            .addValue("limit", query.size)
            .addValue("offset", query.page.toLong() * query.size)

        val where = StringBuilder("WHERE buyer_id = :buyerId")
        if (query.operationTypes.isNotEmpty()) {
            where.append(" AND operation_type IN (:operationTypes)")
            params.addValue("operationTypes", query.operationTypes.map { it.name })
        }

        val total = jdbc.queryForObject(
            "SELECT COUNT(*) FROM commerce.bonus_transactions $where",
            params,
            Long::class.java,
        ) ?: 0L

        val items = jdbc.query(
            """
            SELECT id, buyer_id, amount, operation_type, order_id, admin_user_id, reason, idempotency_key, created_at
            FROM commerce.bonus_transactions
            $where
            ORDER BY created_at DESC, id ASC
            LIMIT :limit OFFSET :offset
            """.trimIndent(),
            params,
            CommerceRowMappers.bonusTransactionRowMapper,
        )

        return BonusTransactionPage(
            items = items,
            page = query.page,
            size = query.size,
            total = total,
        )
    }
}
