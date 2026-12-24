package catalog.web.security

import catalog.domain.model.CatalogActor
import java.util.UUID

/**
 * Извлекает UUID аккаунта из Spring Security principal, учитывая, что
 * JwtAuthenticationFilter кладёт UUID для ROLE_BUYER и CatalogActor для ROLE_SELLER / ROLE_ADMIN.
 */
fun principalAccountId(principal: Any?): UUID? = when (principal) {
    is CatalogActor -> principal.accountId
    is UUID -> principal
    else -> null
}

fun principalIsAdmin(principal: Any?): Boolean =
    principal is CatalogActor && principal.isAdmin()
