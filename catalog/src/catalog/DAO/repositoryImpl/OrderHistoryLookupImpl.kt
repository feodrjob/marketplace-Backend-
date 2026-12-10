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
        val response = client.get().uri("/internal/orders/has-product/{id}", productId).header("X-Internal-Token", token)
            .retrieve().body(tools.jackson.databind.JsonNode::class.java)
            ?: throw CatalogDependencyException("Empty Commerce response")
        val hasOrders = response["hasOrders"]
        if (hasOrders == null || !hasOrders.isBoolean) throw CatalogDependencyException("Invalid Commerce response")
        return hasOrders.booleanValue()
    }
}
