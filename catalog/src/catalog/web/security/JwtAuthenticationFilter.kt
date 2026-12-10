package catalog.web.security

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.JwtException
import io.jsonwebtoken.security.Keys
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import catalog.domain.model.CatalogActor
import catalog.domain.model.CatalogRole
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID

/** Проверяет тот же подписанный access JWT, который выпускает Auth; refresh не принимается. */
@Component
class JwtAuthenticationFilter(@Value("\${catalog.jwt.secret}") secret: String) : OncePerRequestFilter() {
    private val parser = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(secret.toByteArray(Charsets.UTF_8)))
        .requireIssuer("marketplace_auth").build()

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val header = request.getHeader("Authorization")
        if (header != null && header.startsWith("Bearer ")) {
            try {
                val claims = parser.parseSignedClaims(header.substring(7).trim()).payload
                val role = claims["role"] as? String ?: throw IllegalArgumentException("Missing role")
                require(claims["token_use"] == "ACCESS" && claims.expiration != null)
                require(role in setOf("ROLE_BUYER", "ROLE_SELLER", "ROLE_ADMIN"))
                val id = UUID.fromString(requireNotNull(claims.subject))
                val actor: Any = if (role == "ROLE_BUYER") id else CatalogActor(id, if (role == "ROLE_ADMIN") CatalogRole.ADMIN else CatalogRole.SELLER)
                SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
                    actor, null, listOf(SimpleGrantedAuthority(role)),
                )
            } catch (_: JwtException) {
                SecurityContextHolder.clearContext()
            } catch (_: IllegalArgumentException) {
                SecurityContextHolder.clearContext()
            }
        }
        chain.doFilter(request, response)
    }

}
