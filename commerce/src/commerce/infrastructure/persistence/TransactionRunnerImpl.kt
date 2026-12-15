package commerce.infrastructure.persistence

import commerce.domain.repository.TransactionRunner
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate

@Component
class TransactionRunnerImpl(transactionManager: PlatformTransactionManager) : TransactionRunner {
    private val template = TransactionTemplate(transactionManager).apply {
        propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRED
    }

    override fun <T> inTransaction(block: () -> T): T = checkNotNull(template.execute { block() })
}
