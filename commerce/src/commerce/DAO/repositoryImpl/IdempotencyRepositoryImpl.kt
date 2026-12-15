package commerce.DAO.repositoryImpl

import commerce.common.enums.IdempotencyOperation
import commerce.domain.model.CheckoutResult
import commerce.domain.model.IdempotencyLookup
import commerce.domain.model.WalletTopUpResult
import commerce.domain.repository.IdempotencyRepository
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import tools.jackson.databind.json.JsonMapper
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@Repository
class IdempotencyRepositoryImpl(
    private val jdbc: JdbcTemplate,
    private val json: JsonMapper,
) : IdempotencyRepository {
    override fun findTopUp(
        key: String,
        actorId: UUID,
        operation: IdempotencyOperation,
    ): IdempotencyLookup<WalletTopUpResult>? =
        find(key, actorId, operation) { body ->
            json.readValue(body, WalletTopUpResult::class.java)
        }

    override fun saveTopUp(
        key: String,
        actorId: UUID,
        operation: IdempotencyOperation,
        requestHash: String,
        result: WalletTopUpResult,
        now: Instant,
    ) {
        save(key, actorId, operation, requestHash, 200, json.writeValueAsString(result), now)
    }

    override fun findCheckout(key: String, actorId: UUID): IdempotencyLookup<CheckoutResult>? =
        find(key, actorId, IdempotencyOperation.CHECKOUT) { body ->
            json.readValue(body, CheckoutResult::class.java)
        }

    override fun saveCheckout(
        key: String,
        actorId: UUID,
        requestHash: String,
        result: CheckoutResult,
        now: Instant,
    ) {
        save(key, actorId, IdempotencyOperation.CHECKOUT, requestHash, 201, json.writeValueAsString(result), now)
    }

    private fun <T> find(
        key: String,
        actorId: UUID,
        operation: IdempotencyOperation,
        decode: (String) -> T,
    ): IdempotencyLookup<T>? =
        jdbc.query(
            "SELECT request_hash, response_body FROM commerce.idempotency_keys WHERE idempotency_key = ? AND actor_id = ? AND operation = ?",
            { rs, _ ->
                IdempotencyLookup(
                    requestHash = rs.getString("request_hash"),
                    result = decode(rs.getString("response_body")),
                )
            },
            key,
            actorId,
            operation.name,
        ).firstOrNull()

    private fun save(
        key: String,
        actorId: UUID,
        operation: IdempotencyOperation,
        requestHash: String,
        status: Int,
        body: String,
        now: Instant,
    ) {
        jdbc.update(
            """
            INSERT INTO commerce.idempotency_keys(
                idempotency_key, actor_id, operation, request_hash, response_status, response_body, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            key,
            actorId,
            operation.name,
            requestHash,
            status,
            body,
            Timestamp.from(now),
        )
    }
}
