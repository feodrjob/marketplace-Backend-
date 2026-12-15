package commerce.config

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.net.http.HttpClient
import java.time.Duration

/** Настраивает HTTP-клиент Commerce для внутренних запросов в Catalog Service. */
@Configuration
class CatalogClientConfig {
    @Bean
    fun catalogRestClient(
        @Value("\${commerce.catalog.base-url}") baseUrl: String,
        @Value("\${commerce.catalog.connect-timeout:2s}") connectTimeout: Duration,
        @Value("\${commerce.catalog.read-timeout:3s}") readTimeout: Duration,
    ): RestClient {
        val httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build()
        val factory = JdkClientHttpRequestFactory(httpClient)
        factory.setReadTimeout(readTimeout)
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build()
    }
}
