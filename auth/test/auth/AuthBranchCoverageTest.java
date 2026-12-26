package auth;

import auth.common.enums.AccountStatus;
import auth.common.enums.Role;
import auth.common.enums.ThemePreference;
import auth.common.enums.UserRestrictionType;
import auth.DAO.mapper.UserEntityMapper;
import auth.domain.model.ProfilePatch;
import auth.domain.model.TokenSettings;
import auth.domain.model.UserModel;
import auth.domain.model.UserProfile;
import auth.domain.model.UserRestriction;
import auth.domain.model.UserRestrictionState;
import auth.domain.repository.UserModelRepository;
import auth.domain.repository.UserRestrictionRepository;
import auth.domain.service.EmailPolicy;
import auth.domain.service.InnPolicy;
import auth.domain.service.PasswordPolicy;
import auth.domain.service.UserRestrictionService;
import auth.domain.service.UserService;
import auth.exception.InvalidInnException;
import auth.exception.InvalidTokenException;
import auth.exception.ValidationException;
import auth.infrastructure.persistence.entity.BuyerProfileEntity;
import auth.infrastructure.persistence.entity.SellerProfileEntity;
import auth.infrastructure.persistence.entity.UserEntity;
import auth.web.controller.UserController;
import auth.web.dto.user.UpdateProfileRequest;
import auth.web.dto.user.UserProfileResponse;
import auth.web.mapper.AuthDtoMapper;
import auth.web.security.JwtAuthenticationFilter;
import auth.web.security.RestAuthenticationEntryPoint;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthBranchCoverageTest {
    private final Instant now = Instant.parse("2026-12-26T00:00:00Z");

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Политики, JWT без Bearer и точка входа с пустым mapper")
    void coversPoliciesJwtAndEntryPoint() throws Exception {
        EmailPolicy emails = new EmailPolicy();
        assertThrows(ValidationException.class, () -> emails.normalize("user@"));
        assertThrows(ValidationException.class, () -> emails.normalize("user@mail"));

        InnPolicy inns = new InnPolicy();
        assertThrows(ValidationException.class, () -> inns.canonicalize(null));
        assertThrows(ValidationException.class, () -> inns.canonicalize("  "));
        assertThrows(InvalidInnException.class, () -> inns.canonicalize("770123456a"));
        assertThrows(InvalidInnException.class, () -> inns.canonicalize("123"));
        assertEquals("7701234567", inns.canonicalize(" 7701234567 "));
        assertEquals("770123456789", inns.canonicalize("770123456789"));

        PasswordPolicy passwords = new PasswordPolicy();
        assertThrows(ValidationException.class, () -> passwords.check(null));
        assertThrows(ValidationException.class, () -> passwords.check("  "));
        passwords.check("secret");

        byte[] secret = "marketplace-auth-default-secret-key-for-development-32bytes!".getBytes();
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(null, TokenSettings.ACCESS_TTL, TokenSettings.REFRESH_TTL, TokenSettings.ISSUER));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(new byte[8], TokenSettings.ACCESS_TTL, TokenSettings.REFRESH_TTL, TokenSettings.ISSUER));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, null, TokenSettings.REFRESH_TTL, TokenSettings.ISSUER));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, Duration.ZERO, TokenSettings.REFRESH_TTL, TokenSettings.ISSUER));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, Duration.ofMinutes(-1), TokenSettings.REFRESH_TTL, TokenSettings.ISSUER));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, TokenSettings.ACCESS_TTL, null, TokenSettings.ISSUER));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, TokenSettings.ACCESS_TTL, TokenSettings.ACCESS_TTL, TokenSettings.ISSUER));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, TokenSettings.ACCESS_TTL, TokenSettings.REFRESH_TTL, null));
        assertThrows(IllegalArgumentException.class, () -> new TokenSettings(secret, TokenSettings.ACCESS_TTL, TokenSettings.REFRESH_TTL, "  "));
        TokenSettings settings = TokenSettings.marketplaceDefaults(secret);
        assertEquals(secret.length, settings.copySecret().length);

        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(mock(auth.domain.service.TokenService.class));
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletRequest noHeader = new MockHttpServletRequest();
        filter.doFilter(noHeader, new MockHttpServletResponse(), chain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        MockHttpServletRequest basic = new MockHttpServletRequest();
        basic.addHeader(HttpHeaders.AUTHORIZATION, "Basic abc");
        filter.doFilter(basic, new MockHttpServletResponse(), chain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        RestAuthenticationEntryPoint emptyMapper = new RestAuthenticationEntryPoint(null);
        MockHttpServletResponse response = new MockHttpServletResponse();
        emptyMapper.commence(new MockHttpServletRequest("GET", "/api/v1/users/me"), response, null);
        assertEquals(401, response.getStatus());
        RestAuthenticationEntryPoint defaults = new RestAuthenticationEntryPoint();
        MockHttpServletResponse second = new MockHttpServletResponse();
        defaults.commence(new MockHttpServletRequest("GET", "/x"), second, null);
        assertEquals(401, second.getStatus());
    }

    @Test
    @DisplayName("UserModel, сущности и контроллер профиля закрывают оставшиеся ветки")
    void coversModelsEntitiesAndUserController() throws Exception {
        UUID buyerId = UUID.randomUUID();
        UserModel buyer = UserModel.registerBuyer(buyerId, "buyer@mail.ru", "hash", "Ivan", "1", now);
        assertEquals(buyer, buyer);
        assertNotEquals(buyer, UserModel.registerBuyer(UUID.randomUUID(), "buyer@mail.ru", "hash", "Ivan", "1", now));
        assertFalse(buyer.equals(null));
        assertFalse(buyer.equals("x"));
        assertEquals(buyer, buyer.apply(ProfilePatch.builder().fullName("Ivan").phone("1").theme(ThemePreference.SYSTEM).build(), now.plusSeconds(1)));
        UserModel phoneOnly = buyer.apply(ProfilePatch.builder().phone("2").build(), now.plusSeconds(2));
        assertEquals("2", phoneOnly.getPhone());
        assertThrows(auth.exception.ProfileUpdateNotAllowedException.class, () -> buyer.apply(ProfilePatch.builder().description("d").inn("1").build(), now));
        assertThrows(IllegalArgumentException.class, () -> UserModel.registerBuyer(UUID.randomUUID(), null, "hash", "Ivan", "1", now));
        assertThrows(IllegalArgumentException.class, () -> UserModel.registerBuyer(UUID.randomUUID(), "a@mail.ru", " ", "Ivan", "1", now));
        assertThrows(NullPointerException.class, () -> UserModel.registerBuyer(null, "a@mail.ru", "hash", "Ivan", "1", now));
        assertThrows(NullPointerException.class, () -> UserModel.registerBuyer(UUID.randomUUID(), "a@mail.ru", "hash", "Ivan", "1", null));

        UserModel seller = UserModel.registerSeller(UUID.randomUUID(), "seller@mail.ru", "hash", "Shop", "7701234567", "desc", now);
        assertEquals(seller, seller.apply(ProfilePatch.builder().companyName("Shop").description("desc").build(), now.plusSeconds(1)));
        assertThrows(auth.exception.ProfileUpdateNotAllowedException.class, () -> seller.apply(ProfilePatch.builder().phone("1").build(), now));
        UserModel sellerTheme = seller.apply(ProfilePatch.builder().theme(ThemePreference.DARK).build(), now.plusSeconds(3));
        assertEquals(ThemePreference.DARK, sellerTheme.getTheme());
        assertThrows(IllegalArgumentException.class, () -> UserModel.registerSeller(UUID.randomUUID(), "s@mail.ru", "hash", " ", "7701234567", "d", now));
        assertThrows(IllegalArgumentException.class, () -> UserModel.registerSeller(UUID.randomUUID(), "s@mail.ru", "hash", "Shop", " ", "d", now));
        assertThrows(IllegalArgumentException.class, () -> UserModel.restore(UUID.randomUUID(), "b@mail.ru", "hash", Role.BUYER, "Ivan", "1", "Shop", null, null, null, now, now));
        assertThrows(IllegalArgumentException.class, () -> UserModel.restore(UUID.randomUUID(), "s@mail.ru", "hash", Role.SELLER, "Ivan", null, "Shop", "7701234567", null, null, now, now));
        assertThrows(IllegalArgumentException.class, () -> UserModel.restore(UUID.randomUUID(), "a@mail.ru", "hash", Role.ADMIN, "Ivan", null, null, null, null, "ops", now, now));

        UserModel admin = UserModel.restore(UUID.randomUUID(), "admin@mail.ru", "hash", Role.ADMIN, null, null, null, null, null, "ops", now, now);
        assertEquals(admin, admin.apply(ProfilePatch.builder().theme(ThemePreference.SYSTEM).build(), now.plusSeconds(1)));
        UserModel restoredTheme = UserModel.restore(
                buyerId, "buyer@mail.ru", "hash", Role.BUYER, "Ivan", "1", null, null, null, null, null, now, now
        );
        assertEquals(ThemePreference.SYSTEM, restoredTheme.getTheme());

        ProfilePatch empty = ProfilePatch.builder().build();
        assertFalse(empty.hasAnyField());
        assertFalse(empty.isFullNameSpecified());
        ProfilePatch named = ProfilePatch.builder().fullName("Ivan").phone("1").companyName("S").description("d").inn("1").theme(ThemePreference.LIGHT).build();
        assertTrue(named.hasAnyField());
        assertTrue(named.isPhoneSpecified());
        assertTrue(named.isCompanyNameSpecified());
        assertTrue(named.isDescriptionSpecified());
        assertTrue(named.isInnSpecified());
        assertTrue(named.isThemeSpecified());

        UserEntityMapper mapper = new UserEntityMapper();
        UserEntity buyerEntity = mapper.toNewEntity(buyer);
        buyerEntity.setCreatedAt(now);
        buyerEntity.setUpdatedAt(now);
        buyerEntity.setTheme(null);
        assertEquals(ThemePreference.SYSTEM, mapper.toDomain(buyerEntity).getTheme());
        UserModel adminEntitySource = admin;
        UserEntity adminEntity = mapper.toNewEntity(adminEntitySource);
        adminEntity.setCreatedAt(now);
        adminEntity.setUpdatedAt(now);
        mapper.updateProfile(admin, adminEntity);
        mapper.updateProfile(buyer.apply(ProfilePatch.builder().fullName("Petr").build(), now.plusSeconds(4)), buyerEntity);

        UserEntity first = new UserEntity();
        UserEntity second = new UserEntity();
        assertEquals(first, second);
        first.setId(buyerId);
        assertNotEquals(first, second);
        second.setId(buyerId);
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        UserEntity child = new UserEntity() {
            @Override
            protected boolean canEqual(Object other) {
                return false;
            }
        };
        child.setId(buyerId);
        assertNotEquals(first, child);
        java.lang.reflect.Method mark = UserEntity.class.getDeclaredMethod("markNotNew");
        mark.setAccessible(true);
        mark.invoke(first);
        assertFalse(first.isNew());

        BuyerProfileEntity buyerProfile = new BuyerProfileEntity();
        SellerProfileEntity sellerProfile = new SellerProfileEntity();
        assertEquals(buyerProfile, new BuyerProfileEntity());
        assertEquals(sellerProfile, new SellerProfileEntity());
        BuyerProfileEntity buyerChild = new BuyerProfileEntity() {
            @Override
            protected boolean canEqual(Object other) {
                return false;
            }
        };
        SellerProfileEntity sellerChild = new SellerProfileEntity() {
            @Override
            protected boolean canEqual(Object other) {
                return false;
            }
        };
        buyerProfile.setId(buyerId);
        sellerProfile.setId(buyerId);
        buyerChild.setId(buyerId);
        sellerChild.setId(buyerId);
        assertNotEquals(buyerProfile, buyerChild);
        assertNotEquals(sellerProfile, sellerChild);
        sellerProfile.hashCode();

        UserService users = mock(UserService.class);
        AuthDtoMapper dto = new AuthDtoMapper();
        UserProfile profile = new UserProfile(buyerId, "buyer@mail.ru", Role.BUYER, "Ivan", "1", null, null, null, null, ThemePreference.SYSTEM, now, now);
        when(users.getProfile("token")).thenReturn(profile);
        UserController bare = new UserController(users, dto);
        assertThrows(InvalidTokenException.class, () -> bare.getCurrentUser(null));
        assertThrows(InvalidTokenException.class, () -> bare.getCurrentUser("Basic abc"));
        UserProfileResponse plain = bare.getCurrentUser("Bearer token").getBody();
        assertEquals(buyerId, plain.getId());

        UserRestrictionService restrictions = mock(UserRestrictionService.class);
        when(restrictions.getState(buyerId)).thenReturn(new UserRestrictionState(buyerId, AccountStatus.ACTIVE, List.of()));
        @SuppressWarnings("unchecked")
        ObjectProvider<UserRestrictionService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(restrictions);
        UserController enriched = new UserController(users, dto, provider);
        assertEquals(AccountStatus.ACTIVE, enriched.getCurrentUser("Bearer token").getBody().getStatus());
        when(provider.getIfAvailable()).thenReturn(null);
        assertEquals(buyerId, enriched.getCurrentUser("Bearer token").getBody().getId());
        when(users.updateProfile(org.mockito.ArgumentMatchers.any())).thenReturn(profile);
        assertEquals(buyerId, enriched.updateCurrentUser("Bearer token", new UpdateProfileRequest()).getBody().getId());

        UserModelRepository userRepo = mock(UserModelRepository.class);
        UserRestrictionRepository restrictionRepo = mock(UserRestrictionRepository.class);
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        UserRestrictionService service = new UserRestrictionService(userRepo, restrictionRepo, clock);
        when(userRepo.findById(buyerId)).thenReturn(Optional.of(buyer));
        UserRestriction login = new UserRestriction(UUID.randomUUID(), buyerId, UserRestrictionType.LOGIN, "spam", buyerId, now, null);
        when(restrictionRepo.findActiveByUserId(buyerId, now)).thenReturn(List.of(login));
        assertEquals(AccountStatus.BANNED, service.getState(buyerId).getStatus());
        when(restrictionRepo.findActiveByUserIds(List.of(buyerId), now)).thenReturn(Map.of(buyerId, List.of(login)));
        assertEquals(AccountStatus.BANNED, service.getStatesByUserIds(List.of(buyerId)).get(buyerId).getStatus());
        when(restrictionRepo.findActiveByUserIds(List.of(buyerId), now)).thenReturn(Map.of());
        assertEquals(AccountStatus.ACTIVE, service.getStatesByUserIds(List.of(buyerId)).get(buyerId).getStatus());
        assertTrue(service.getStatesByUserIds(List.of()).isEmpty());
    }
}
