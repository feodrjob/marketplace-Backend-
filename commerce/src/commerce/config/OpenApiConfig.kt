package commerce.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityScheme
import io.swagger.v3.oas.models.servers.Server
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {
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
