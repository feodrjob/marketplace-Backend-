package commerce.domain.service

import commerce.common.enums.BonusOperationType
import commerce.common.enums.IdempotencyOperation
import commerce.common.enums.TopUpMethod
import commerce.domain.model.BonusTransactionModel
import commerce.domain.model.BonusTransactionPage
import commerce.domain.model.BonusTransactionQuery
import commerce.domain.model.WalletModel
import commerce.domain.model.WalletTopUpResult
import commerce.domain.repository.BonusTransactionRepository
import commerce.domain.repository.IdempotencyRepository
import commerce.domain.repository.TransactionRunner
import commerce.domain.repository.WalletRepository
import commerce.exception.BusinessConflictException
import commerce.exception.CommerceAccessDeniedException
import commerce.exception.FieldValidationException
import java.security.MessageDigest
import java.time.Clock
import java.util.UUID

class WalletService(
    private val wallets: WalletRepository,
    private val transactions: BonusTransactionRepository,
    private val idempotency: IdempotencyRepository,
    private val txRunner: TransactionRunner,
    private val clock: Clock = Clock.systemUTC(),
) {
    fun openWallet(buyerId: UUID): WalletModel = wallets.findOrCreate(buyerId, clock.instant())

    fun getWallet(buyerId: UUID): WalletModel = wallets.findOrCreate(buyerId, clock.instant())

    fun listTransactions(buyerId: UUID, query: BonusTransactionQuery): BonusTransactionPage =
        transactions.findByBuyerId(buyerId, query)

    fun selfTopUp(
        buyerId: UUID,
        idempotencyKey: String,
        amount: Long,
        method: TopUpMethod?,
    ): WalletTopUpResult {
        val errors = LinkedHashMap<String, String>()
        if (amount !in 1..MAX_TOPUP_AMOUNT) {
            errors["amount"] = "Сумма пополнения должна быть от 1 до $MAX_TOPUP_AMOUNT"
        }
        if (method == null) {
            errors["method"] = "Способ пополнения обязателен"
        }
        if (errors.isNotEmpty()) throw FieldValidationException(errors)

        val verifiedMethod = requireNotNull(method)
        val requestHash = sha256("SELF:$buyerId:$amount:${verifiedMethod.name}")
        return txRunner.inTransaction {
            val now = clock.instant()
            val wallet = wallets.findOrCreateForUpdate(buyerId, now)
            val existing = idempotency.findTopUp(idempotencyKey, buyerId, IdempotencyOperation.SELF_TOPUP)
            if (existing != null) {
                if (existing.requestHash != requestHash) {
                    throw BusinessConflictException("Idempotency-Key уже использован с другими параметрами")
                }
                return@inTransaction existing.result
            }

            val updatedWallet = wallets.updateBalance(buyerId, Math.addExact(wallet.balance, amount), wallet.version + 1, now)
            val tx = transactions.save(
                BonusTransactionModel(
                    id = UUID.randomUUID(),
                    buyerId = buyerId,
                    amount = amount,
                    operationType = BonusOperationType.SELF_TOPUP,
                    orderId = null,
                    adminUserId = null,
                    reason = "Пополнение через СБП (Fake SBP)",
                    idempotencyKey = idempotencyKey,
                    createdAt = now,
                ),
            )
            val result = WalletTopUpResult(updatedWallet, tx)
            idempotency.saveTopUp(idempotencyKey, buyerId, IdempotencyOperation.SELF_TOPUP, requestHash, result, now)
            result
        }
    }

    fun adminTopUp(
        adminId: UUID,
        targetUserId: UUID,
        idempotencyKey: String,
        amount: Long,
        reason: String?,
    ): WalletTopUpResult {
        if (adminId == targetUserId) {
            throw CommerceAccessDeniedException("Администратор не может начислять бонусы сам себе")
        }
        val errors = LinkedHashMap<String, String>()
        if (amount !in 1..MAX_TOPUP_AMOUNT) {
            errors["amount"] = "Сумма начисления должна быть от 1 до $MAX_TOPUP_AMOUNT"
        }
        val normalizedReason = reason?.trim().orEmpty()
        if (normalizedReason.isEmpty()) {
            errors["reason"] = "Причина начисления обязательна"
        }
        if (errors.isNotEmpty()) throw FieldValidationException(errors)

        val requestHash = sha256("ADMIN:$targetUserId:$amount:$normalizedReason")
        return txRunner.inTransaction {
            val now = clock.instant()
            val wallet = wallets.findOrCreateForUpdate(targetUserId, now)
            val existing = idempotency.findTopUp(idempotencyKey, adminId, IdempotencyOperation.ADMIN_TOPUP)
            if (existing != null) {
                if (existing.requestHash != requestHash) {
                    throw BusinessConflictException("Idempotency-Key уже использован с другими параметрами")
                }
                return@inTransaction existing.result
            }

            val updatedWallet = wallets.updateBalance(targetUserId, Math.addExact(wallet.balance, amount), wallet.version + 1, now)
            val tx = transactions.save(
                BonusTransactionModel(
                    id = UUID.randomUUID(),
                    buyerId = targetUserId,
                    amount = amount,
                    operationType = BonusOperationType.ADMIN_TOPUP,
                    orderId = null,
                    adminUserId = adminId,
                    reason = normalizedReason,
                    idempotencyKey = idempotencyKey,
                    createdAt = now,
                ),
            )
            val result = WalletTopUpResult(updatedWallet, tx)
            idempotency.saveTopUp(idempotencyKey, adminId, IdempotencyOperation.ADMIN_TOPUP, requestHash, result, now)
            result
        }
    }

    companion object {
        const val MAX_TOPUP_AMOUNT = 50_000L

        internal fun sha256(value: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
