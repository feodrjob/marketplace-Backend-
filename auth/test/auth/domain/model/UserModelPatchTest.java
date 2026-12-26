package auth.domain.model;

import auth.common.enums.Role;
import auth.common.enums.ThemePreference;
import auth.exception.ProfileUpdateNotAllowedException;
import auth.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UserModelPatchTest {

    private final Instant now = Instant.parse("2026-12-26T00:00:00Z");
    private final Instant later = now.plusSeconds(10);

    @Test
    @DisplayName("Покупатель меняет имя и тему, продавец и админ ограничены своими полями")
    void appliesRoleSpecificPatches() {
        UserModel buyer = UserModel.registerBuyer(UUID.randomUUID(), "buyer@mail.ru", "hash", "Ivan", "1", now);
        assertSame(buyer, buyer.apply(ProfilePatch.builder().build(), later));
        UserModel renamed = buyer.apply(ProfilePatch.builder().fullName(" Petr ").theme(ThemePreference.DARK).build(), later);
        assertEquals("Petr", renamed.getFullName());
        assertEquals(ThemePreference.DARK, renamed.getTheme());
        assertThrows(ProfileUpdateNotAllowedException.class, () -> buyer.apply(ProfilePatch.builder().companyName("Shop").build(), later));
        assertThrows(ValidationException.class, () -> buyer.apply(ProfilePatch.builder().theme(null).build(), later));

        UserModel seller = UserModel.registerSeller(UUID.randomUUID(), "seller@mail.ru", "hash", "Shop", "7701234567", "desc", now);
        assertSame(seller, seller.apply(ProfilePatch.builder().inn("7701234567").build(), later));
        UserModel updated = seller.apply(ProfilePatch.builder().companyName(" New ").description("  ").build(), later);
        assertEquals("New", updated.getCompanyName());
        assertEquals(null, updated.getDescription());
        assertThrows(ProfileUpdateNotAllowedException.class, () -> seller.apply(ProfilePatch.builder().fullName("X").build(), later));
        assertThrows(ProfileUpdateNotAllowedException.class, () -> seller.apply(ProfilePatch.builder().inn("0000000000").build(), later));
        assertThrows(ValidationException.class, () -> seller.apply(ProfilePatch.builder().companyName(" ").build(), later));

        UserModel admin = UserModel.restore(
                UUID.randomUUID(), "admin@mail.ru", "hash", Role.ADMIN,
                null, null, null, null, null, "ops", now, now
        );
        assertSame(admin, admin.apply(ProfilePatch.builder().build(), later));
        assertEquals(ThemePreference.LIGHT, admin.apply(ProfilePatch.builder().theme(ThemePreference.LIGHT).build(), later).getTheme());
        assertThrows(ProfileUpdateNotAllowedException.class, () -> admin.apply(ProfilePatch.builder().fullName("X").phone("1").companyName("S").description("d").inn("1").build(), later));
        assertThrows(IllegalArgumentException.class, () -> UserModel.registerBuyer(UUID.randomUUID(), " ", "hash", "Ivan", null, now));
    }
}
