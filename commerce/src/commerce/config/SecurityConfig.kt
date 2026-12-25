package commerce.config

import commerce.web.dto.error.ProblemResponse
import commerce.web.security.JwtAuthenticationFilter
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.Customizer
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import tools.jackson.databind.json.JsonMapper
import java.time.Instant

@Configuration
class SecurityConfig {
    @Bean
    fun securityFilterChain(http: HttpSecurity, jwt: JwtAuthenticationFilter, json: JsonMapper) = http
        .csrf { it.disable() }
        .cors(Customizer.withDefaults())
        .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
        .exceptionHandling {
            it.authenticationEntryPoint { request, response, _ ->
                response.status = 401
                response.contentType = "application/problem+json"
                json.writeValue(
                    response.outputStream,
                    ProblemResponse(
                        type = "about:blank",
                        title = "Unauthorized",
                        status = 401,
                        detail = "Access token required",
                        instance = request.requestURI,
                        timestamp = Instant.now(),
                    ),
                )
            }
            it.accessDeniedHandler { request, response, _ ->
                response.status = 403
                response.contentType = "application/problem+json"
                json.writeValue(
                    response.outputStream,
                    ProblemResponse(
                        type = "about:blank",
                        title = "Forbidden",
                        status = 403,
                        detail = "Insufficient role permissions",
                        instance = request.requestURI,
                        timestamp = Instant.now(),
                    ),
                )
            }
        }
        .authorizeHttpRequests {
            it.requestMatchers("/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html", "/openapi/**", "/error").permitAll()
                .requestMatchers("/internal/orders/**", "/internal/wallets/**").permitAll()
                .requestMatchers("/api/v1/cart/**", "/api/v1/wallet/**", "/api/v1/orders/**").hasRole("BUYER")
                .requestMatchers("/api/v1/seller/**").hasRole("SELLER")
                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                .anyRequest().denyAll()
        }
        .addFilterBefore(jwt, UsernamePasswordAuthenticationFilter::class.java)
        .build()

    @Bean
    fun corsConfigurationSource(
        @Value("\${commerce.cors.allowed-origins:http://localhost:5173,http://localhost:3000}") origins: String,
    ): UrlBasedCorsConfigurationSource {
        val configuration = CorsConfiguration()
        configuration.allowedOrigins = origins.split(',').map(String::trim).filter(String::isNotEmpty)
        configuration.allowedMethods = listOf("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
        configuration.exposedHeaders = listOf("Location")
        configuration.allowedHeaders = listOf("Authorization", "Content-Type", "Idempotency-Key")
        return UrlBasedCorsConfigurationSource().apply { registerCorsConfiguration("/api/v1/**", configuration) }
    }
}
