package catalog.config

import catalog.web.dto.error.ProblemResponse
import catalog.web.security.JwtAuthenticationFilter
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.config.Customizer
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import tools.jackson.databind.json.JsonMapper
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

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
                json.writeValue(response.outputStream, ProblemResponse(type = "about:blank", timestamp = java.time.Instant.now(), title = "Unauthorized", status = 401, detail = "Access token required", instance = request.requestURI))
            }
            it.accessDeniedHandler { request, response, _ ->
                response.status = 403
                response.contentType = "application/problem+json"
                json.writeValue(response.outputStream, ProblemResponse(type = "about:blank", timestamp = java.time.Instant.now(), title = "Forbidden", status = 403, detail = "Seller or admin role required", instance = request.requestURI))
            }
        }
        .authorizeHttpRequests {
            it.requestMatchers("/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html", "/openapi/**", "/error").permitAll()
                .requestMatchers("/api/v1/seller/**").hasRole("SELLER")
                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/v1/catalog/products/*/reviews", "/api/v1/reports").authenticated()
                .requestMatchers("/api/v1/favorites/**").hasAnyRole("BUYER", "ADMIN")
                .requestMatchers("/api/v1/reviews/**").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/catalog/**").permitAll()
                .requestMatchers("/internal/media/**", "/internal/products/**").permitAll()
                .anyRequest().denyAll()
        }
        .addFilterBefore(jwt, UsernamePasswordAuthenticationFilter::class.java)
        .build()

    @Bean
    fun corsConfigurationSource(@Value("\${catalog.cors.allowed-origins:http://localhost:5173,http://localhost:3000}") origins: String): UrlBasedCorsConfigurationSource {
        val configuration = CorsConfiguration()
        configuration.allowedOrigins = origins.split(',').map(String::trim).filter(String::isNotEmpty)
        configuration.allowedMethods = listOf("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
        configuration.exposedHeaders = listOf("Location")
        configuration.allowedHeaders = listOf("Authorization", "Content-Type")
        return UrlBasedCorsConfigurationSource().apply { registerCorsConfiguration("/api/v1/**", configuration) }
    }
}
