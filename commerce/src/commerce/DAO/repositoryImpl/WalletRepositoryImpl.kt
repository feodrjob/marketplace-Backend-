package commerce.DAO.repositoryImpl

import commerce.DAO.mapper.CommerceRowMappers
import commerce.domain.model.WalletModel
import commerce.domain.repository.WalletRepository
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@Repository
class WalletRepositoryImpl(private val jdbc: JdbcTemplate) : WalletRepository {
    override fun findOrCreate(buyerId: UUID, now: Instant): WalletModel {
        ensureExists(buyerId, now)
        return jdbc.queryForObject(
            "SELECT buyer_id, balance, version, updated_at FROM commerce.wallets WHERE buyer_id = ?",
            CommerceRowMappers.walletRowMapper,
            buyerId,
        )
    }

    override fun findOrCreateForUpdate(buyerId: UUID, now: Instant): WalletModel {
        ensureExists(buyerId, now)
        return jdbc.queryForObject(
            "SELECT buyer_id, balance, version, updated_at FROM commerce.wallets WHERE buyer_id = ? FOR UPDATE",
            CommerceRowMappers.walletRowMapper,
            buyerId,
        )
    }

    override fun updateBalance(buyerId: UUID, newBalance: Long, newVersion: Long, now: Instant): WalletModel {
        val ts = Timestamp.from(now)
        jdbc.update(
            "UPDATE commerce.wallets SET balance = ?, version = ?, updated_at = ? WHERE buyer_id = ?",
            newBalance,
            newVersion,
            ts,
            buyerId,
        )
        return WalletModel(buyerId = buyerId, balance = newBalance, version = newVersion, updatedAt = now)
    }

    private fun ensureExists(buyerId: UUID, now: Instant) {
        jdbc.update(
            "INSERT INTO commerce.wallets(buyer_id, balance, version, updated_at) VALUES (?, 0, 0, ?) ON CONFLICT (buyer_id) DO NOTHING",
            buyerId,
            Timestamp.from(now),
        )
    }
}
