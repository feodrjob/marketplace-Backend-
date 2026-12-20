package auth.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {
    @Bean
    public OpenApiCustomizer authComponents() {
        return new AuthOpenApiComponents();
    }

    @Bean
    public OpenAPI authOpenAPI() {
        return new OpenAPI()
                .addServersItem(new Server().url("/").description("Текущий origin, порт Auth по умолчанию 8081"))
                .info(new Info()
                        .title("Т-Маркет — Auth Service")
                        .version("1.0.0")
                        .description("Один аккаунт имеет одну роль. Access JWT действует 15 минут. " +
                                "Refresh JWT хранится в HttpOnly cookie 30 дней. Очистка cookie не отзывает ранее выпущенные JWT."))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Короткоживущий access JWT."))
                        .addSecuritySchemes("refreshCookie", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE)
                                .name("refreshToken")
                                .description("Refresh JWT в HttpOnly cookie.")));
    }
}
