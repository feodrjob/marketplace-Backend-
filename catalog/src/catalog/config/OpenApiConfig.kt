package catalog.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.security.SecurityScheme
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.servers.Server
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/*
* Настраивает генерируемый OpenAPI контракт публичного каталога
* */
@Configuration
class OpenApiConfig {
    @Bean
    fun catalogOpenAPI(): OpenAPI = OpenAPI()
        .components(Components().addSecuritySchemes("bearerAuth", SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
        .info(
            Info()
                .title("Т-Маркет — Catalog Service")
                .version("1.0.0")
                .description(
                    "Контракт витрины US-2.1–2.2 и управления ассортиментом US-3.2–3.4. " +
                        "Публичная витрина доступна без JWT; управление требует access JWT и роль SELLER/ADMIN. Цена указана в целых бонусах. " +
                        "Поиск выполняется в Elasticsearch, карточки читаются из PostgreSQL. " +
                        "Устаревший индекс может содержать уже недоступные товары: они исключаются из карточек, " +
                        "но могут оставаться в total. Изображения загружаются отдельно через Media.",
                ),
        )
        .servers(listOf(Server().url("/").description("Текущий origin, порт Catalog по умолчанию 8083")))
}
