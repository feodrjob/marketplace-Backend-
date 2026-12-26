package catalog.web

import catalog.domain.model.CatalogActor
import catalog.domain.model.CatalogRole
import catalog.web.security.principalAccountId
import catalog.web.security.principalIsAdmin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.UUID

class ActorPrincipalSupportTest {
    private val id = UUID.fromString("00000000-0000-0000-0000-000000000021")

    @Test
    @DisplayName("UUID покупателя и CatalogActor продавца или админа")
    fun readsBuyerUuidAndCatalogActor() {
        assertEquals(id, principalAccountId(id))
        assertEquals(id, principalAccountId(CatalogActor(id, CatalogRole.SELLER)))
        assertNull(principalAccountId("buyer"))
        assertNull(principalAccountId(null))
        assertTrue(principalIsAdmin(CatalogActor(id, CatalogRole.ADMIN)))
        assertFalse(principalIsAdmin(CatalogActor(id, CatalogRole.SELLER)))
        assertFalse(principalIsAdmin(id))
        assertFalse(principalIsAdmin(null))
    }
}
