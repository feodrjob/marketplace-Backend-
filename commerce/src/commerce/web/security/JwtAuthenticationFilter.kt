package commerce.web.security

import commerce.common.enums.CommerceRole
import commerce.domain.model.CommerceActor
import io.jsonwebtoken.JwtException
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID

/** Проверяет access JWT, выпущенный Auth Service; refresh-токены отклоняются. */
@Component
class JwtAuthenticationFilter(@Value("\${commerce.jwt.secret}") secret: String) : OncePerRequestFilter() {
    private val parser = Jwts.parser()
        .verifyWith(Keys.hmacShaKeyFor(secret.toByteArray(Charsets.UTF_8)))
        .requireIssuer("marketplace_auth")
        .build()

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val header = request.getHeader("Authorization")
        if (header != null && header.startsWith("Bearer ")) {
            try {
                val claims = parser.parseSignedClaims(header.substring(7).trim()).payload
                val roleClaim = claims["role"] as? String ?: throw IllegalArgumentException("Missing role")
                require(claims["token_use"] == "ACCESS" && claims.expiration != null)
                val role = when (roleClaim) {
                    "ROLE_BUYER" -> CommerceRole.BUYER
                    "ROLE_SELLER" -> CommerceRole.SELLER
                    "ROLE_ADMIN" -> CommerceRole.ADMIN
                    else -> throw IllegalArgumentException("Unsupported role: $roleClaim")
                }
                val id = UUID.fromString(requireNotNull(claims.subject))
                val actor = CommerceActor(id, role)
                SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
                    actor,
                    null,
                    listOf(SimpleGrantedAuthority(roleClaim)),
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
