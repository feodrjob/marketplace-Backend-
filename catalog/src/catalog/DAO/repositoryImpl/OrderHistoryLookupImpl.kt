package catalog.DAO.repositoryImpl

import catalog.domain.repository.OrderHistoryLookup
import catalog.exception.CatalogDependencyException
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.util.UUID

@Component
class OrderHistoryLookupImpl(@param:Qualifier("commerceRestClient") private val client: RestClient,
    @param:Value("\${catalog.commerce.internal-token:}") private val token: String) : OrderHistoryLookup {
    override fun hasOrders(productId: UUID): Boolean {
        if (token.isBlank()) throw CatalogDependencyException("Commerce service token is not configured")
        return client.get().uri("/internal/orders/has-product/{id}", productId).header("X-Internal-Token", token)
            .retrieve().body(HistoryResponse::class.java)?.hasOrders
            ?: throw CatalogDependencyException("Empty Commerce response")
    }
    data class HistoryResponse(val hasOrders: Boolean? = null)
}
