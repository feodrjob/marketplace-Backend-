package catalog.DAO.repositoryImpl

import catalog.domain.model.SellerShop
import catalog.domain.model.SellerShopPage
import catalog.domain.repository.SellerShopLookup
import catalog.exception.SellerShopUnavailableException
import catalog.infrastructure.auth.PublicSellerPagePayload
import catalog.infrastructure.auth.SellerShopResponse
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.util.UUID

/**
 * Получает публичные данные магазинов и список продавцов через Auth.
 */
@Component
class SellerShopLookupImpl(
    @param:Qualifier("authRestClient") private val client: RestClient,
) : SellerShopLookup {

    override fun findBySellerId(sellerId: UUID): SellerShop? {
        try {
            val response = client.get()
                .uri("/api/v1/sellers/{sellerId}/shop", sellerId)
                .retrieve()
                .body(SellerShopResponse::class.java)
                ?: throw SellerShopUnavailableException(
                    IllegalStateException("Auth вернул пустой ответ магазина"),
                )

            if (response.sellerId != sellerId) {
                throw SellerShopUnavailableException(
                    IllegalStateException("Auth вернул данные другого продавца"),
                )
            }

            return SellerShop(response.sellerId, response.companyName, response.description)
        } catch (exception: HttpClientErrorException.NotFound) {
            return null
        } catch (exception: RestClientException) {
            throw SellerShopUnavailableException(exception)
        } catch (exception: IllegalArgumentException) {
            throw SellerShopUnavailableException(exception)
        }
    }

    override fun searchPublic(query: String, page: Int, size: Int): SellerShopPage {
        try {
            val response = client.get()
                .uri { builder ->
                    builder.path("/api/v1/sellers")
                        .queryParam("q", "{q}")
                        .queryParam("page", page)
                        .queryParam("size", size)
                        .build(query)
                }
                .retrieve()
                .body(PublicSellerPagePayload::class.java)
                ?: throw SellerShopUnavailableException(
                    IllegalStateException("Auth вернул пустой список продавцов"),
                )
            return SellerShopPage(
                items = response.items.map { SellerShop(it.sellerId, it.companyName, it.description) },
                page = response.page,
                size = response.size,
                total = response.total,
            )
        } catch (exception: RestClientException) {
            throw SellerShopUnavailableException(exception)
        } catch (exception: IllegalArgumentException) {
            throw SellerShopUnavailableException(exception)
        }
    }
}
