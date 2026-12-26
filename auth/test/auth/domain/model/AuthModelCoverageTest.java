package auth.domain.model;

import auth.common.enums.Role;
import auth.common.enums.ThemePreference;
import auth.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthModelCoverageTest {

    @Test
    @DisplayName("Настройки токена, роль, патч профиля и поля UserModel")
    void coversTokenSettingsRolePatchAndUserFields() {
        byte[] secret = "marketplace-auth-default-secret-key-for-development-32bytes!".getBytes();
        TokenSettings settings = TokenSettings.marketplaceDefaults(secret);
        assertEquals(TokenSettings.ISSUER, settings.getIssuer());
        assertArrayEquals(secret, settings.copySecret());
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(null, TokenSettings.ACCESS_TTL, TokenSettings.REFRESH_TTL, "iss"));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(new byte[8], TokenSettings.ACCESS_TTL, TokenSettings.REFRESH_TTL, "iss"));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, null, TokenSettings.REFRESH_TTL, "iss"));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, Duration.ZERO, TokenSettings.REFRESH_TTL, "iss"));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, Duration.ofMinutes(-1), TokenSettings.REFRESH_TTL, "iss"));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, TokenSettings.ACCESS_TTL, null, "iss"));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, TokenSettings.ACCESS_TTL, TokenSettings.ACCESS_TTL, "iss"));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, TokenSettings.ACCESS_TTL, TokenSettings.REFRESH_TTL, " "));

        assertEquals("ROLE_BUYER", Role.BUYER.authority());
        assertEquals(Role.ADMIN, Role.fromAuthority("ROLE_ADMIN"));
        assertThrows(IllegalArgumentException.class, () -> Role.fromAuthority("BUYER"));

        ProfilePatch empty = ProfilePatch.builder().build();
        assertFalse(empty.hasAnyField());
        ProfilePatch full = ProfilePatch.builder()
                .fullName("A").phone("1").companyName("S").description("d").inn("1").theme(ThemePreference.SYSTEM)
                .build();
        assertTrue(full.hasAnyField());
        assertTrue(ProfilePatch.builder().phone("1").build().hasAnyField());
        assertTrue(ProfilePatch.builder().description("d").build().hasAnyField());
        assertTrue(ProfilePatch.builder().inn("1").build().hasAnyField());
        assertTrue(ProfilePatch.builder().theme(ThemePreference.LIGHT).build().hasAnyField());

        Instant now = Instant.parse("2026-12-26T00:00:00Z");
        UserModel buyer = UserModel.registerBuyer(UUID.randomUUID(), "b@mail.ru", "hash", "Ivan", "1", now);
        assertSame(buyer, buyer.apply(ProfilePatch.builder().fullName("Ivan").phone("1").build(), now.plusSeconds(1)));
        assertEquals("2", buyer.apply(ProfilePatch.builder().phone("2").build(), now.plusSeconds(1)).getPhone());
        assertThrows(auth.exception.ProfileUpdateNotAllowedException.class,
                () -> buyer.apply(ProfilePatch.builder().description("x").inn("1").build(), now));
        UserModel seller = UserModel.registerSeller(UUID.randomUUID(), "s@mail.ru", "hash", "Shop", "7701234567", "desc", now);
        assertThrows(auth.exception.ProfileUpdateNotAllowedException.class,
                () -> seller.apply(ProfilePatch.builder().phone("1").build(), now));
        assertEquals(ThemePreference.DARK, seller.apply(ProfilePatch.builder().theme(ThemePreference.DARK).build(), now.plusSeconds(1)).getTheme());
        assertThrows(ValidationException.class, () -> seller.apply(ProfilePatch.builder().theme(null).build(), now));
        assertThrows(IllegalArgumentException.class, () -> UserModel.registerSeller(UUID.randomUUID(), "s@mail.ru", "hash", " ", "7701234567", null, now));
        assertThrows(IllegalArgumentException.class, () -> UserModel.restore(
                UUID.randomUUID(), "a@mail.ru", "hash", Role.ADMIN, "Name", null, null, null, null, null, now, now));
        assertThrows(IllegalArgumentException.class, () -> UserModel.restore(
                UUID.randomUUID(), "b@mail.ru", "hash", Role.BUYER, "Ivan", null, "Shop", null, null, null, now, now));
        assertThrows(NullPointerException.class, () -> buyer.apply(null, now));
        assertThrows(NullPointerException.class, () -> buyer.apply(empty, null));
        UserModel restored = UserModel.restore(
                UUID.randomUUID(), "b@mail.ru", "hash", Role.BUYER, "Ivan", null, null, null, null, null,
                null, now, now);
        assertEquals(ThemePreference.SYSTEM, restored.getTheme());
    }
}
