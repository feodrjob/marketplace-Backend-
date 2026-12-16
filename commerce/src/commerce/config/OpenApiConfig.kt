package commerce.config

import commerce.web.dto.AddCartItemRequest
import commerce.web.dto.SelfTopUpWalletRequest
import commerce.web.dto.TopUpWalletRequest
import commerce.web.dto.UpdateCartItemRequest
import commerce.web.dto.UpdateOrderStatusRequest
import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityScheme
import io.swagger.v3.oas.models.servers.Server
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {
    @Bean
    fun commerceRequestSchemas(): OpenApiCustomizer = OpenApiCustomizer { api ->
        // DTOs accept null during deserialization so the handlers can report validation errors.
        val validatedRequests = listOf(
            AddCartItemRequest::class.java,
            UpdateCartItemRequest::class.java,
            SelfTopUpWalletRequest::class.java,
            TopUpWalletRequest::class.java,
            UpdateOrderStatusRequest::class.java,
        )
        val schemas = api.components?.schemas.orEmpty()
        for (request in validatedRequests) {
            val schema = schemas[request.simpleName] ?: continue
            for (name in schema.required.orEmpty()) {
                val property = schema.properties?.get(name) ?: continue
                property.types = property.types?.minus("null")
            }
        }
    }

    @Bean
    fun commerceOpenAPI(): OpenAPI = OpenAPI()
        .components(
            Components().addSecuritySchemes(
                "bearerAuth",
                SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"),
            ),
        )
        .info(
            Info()
                .title("Т-Маркет — Commerce Service")
                .version("1.0.0")
                .description(
                    "Контракт Commerce Service: корзина (US-4.1), бонусный кошелёк (US-5.1–5.2), " +
                        "чекаут (US-5.3) и управление заказами (US-6.1–6.3).",
                ),
        )
        .servers(listOf(Server().url("/").description("Текущий origin, порт Commerce по умолчанию 8084")))
}
