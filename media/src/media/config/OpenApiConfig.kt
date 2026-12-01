package media.config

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
    fun mediaOpenApi(): OpenAPI = OpenAPI()
        .info(Info().title("Marketplace Media API").version("1.0.0").description("US-3.1. JSON → Presigned PUT → confirm. JPEG/PNG/WEBP, 10 MiB, TTL 15 минут. Создание товаров относится к US-3.3."))
        .servers(listOf(Server().url("/").description("Текущий origin, порт Media по умолчанию 8082")))
        .components(Components().addSecuritySchemes("bearerAuth", SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
}
