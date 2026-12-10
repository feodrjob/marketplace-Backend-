package catalog.config

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.net.http.HttpClient
import java.time.Duration

@Configuration
class InternalClientConfig {
    @Bean fun mediaRestClient(@Value("\${catalog.media.base-url}") baseUrl: String): RestClient = client(baseUrl)
    @Bean fun commerceRestClient(@Value("\${catalog.commerce.base-url}") baseUrl: String): RestClient = client(baseUrl)
    private fun client(baseUrl: String): RestClient {
        val factory = JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build())
        factory.setReadTimeout(Duration.ofSeconds(3))
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build()
    }
}
