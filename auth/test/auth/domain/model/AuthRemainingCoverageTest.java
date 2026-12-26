package auth.domain.model;

import auth.common.enums.Role;
import auth.common.enums.ThemePreference;
import auth.domain.mapper.UserProfileMapper;
import auth.domain.repository.UserModelRepository;
import auth.domain.service.AuthenticationService;
import auth.domain.service.EmailPolicy;
import auth.domain.service.IdGenerator;
import auth.domain.service.InnPolicy;
import auth.domain.service.PasswordPolicy;
import auth.domain.service.TokenService;
import auth.exception.ValidationException;
import auth.web.dto.auth.AccessTokenResponse;
import auth.web.dto.auth.AuthResponse;
import auth.web.dto.auth.LoginRequest;
import auth.web.dto.auth.RegisterBuyerRequest;
import auth.web.dto.auth.RegisterSellerRequest;
import auth.web.dto.error.ProblemResponse;
import auth.web.dto.error.ValidationProblemResponse;
import auth.web.dto.user.UpdateProfileRequest;
import auth.web.dto.user.UserProfileResponse;
import auth.web.dto.user.UserRestrictionResponse;
import auth.infrastructure.persistence.entity.BuyerProfileEntity;
import auth.infrastructure.persistence.entity.SellerProfileEntity;
import auth.infrastructure.persistence.entity.UserEntity;
import auth.web.mapper.AuthDtoMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthRemainingCoverageTest {
    @Test
    @DisplayName("Конструкторы DTO, пустой patch и карта ошибок валидации")
    void coversDtoConstructorsAndValidationMap() {
        new AccessTokenResponse();
        AccessTokenResponse.builder().accessToken("a").build();
        new AuthResponse();
        AuthResponse.builder().accessToken("a").user(null).build();
        new LoginRequest();
        LoginRequest.builder().email("a@mail.ru").password("password-1").build();
        new RegisterBuyerRequest();
        RegisterBuyerRequest.builder().email("a@mail.ru").password("password-1").fullName("Ivan").phone("1").build();
        new RegisterSellerRequest();
        RegisterSellerRequest.builder().email("a@mail.ru").password("password-1").companyName("Shop").inn("7701234567").description("d").build();
        new ProblemResponse();
        new ValidationProblemResponse();
        new UserProfileResponse();
        new UserRestrictionResponse(
                UUID.randomUUID(),
                auth.common.enums.UserRestrictionType.LOGIN,
                "spam",
                null,
                null,
                Instant.parse("2026-12-26T00:00:00Z")
        );

        AuthDtoMapper mapper = new AuthDtoMapper();
        assertNotNull(mapper.toPatch(null));
        UpdateProfileRequest request = new UpdateProfileRequest();
        request.setTheme(ThemePreference.DARK);
        assertEquals(ThemePreference.DARK, mapper.toPatch(request).getTheme());

        assertEquals("bad", new ValidationException(Map.of("email", "bad")).getDetails().get("email"));
        assertThrows(IllegalArgumentException.class, () -> new ValidationException(Map.of()));

        TokenClaims claims = new TokenClaims(UUID.randomUUID(), "a@mail.ru", Role.BUYER, TokenUse.ACCESS, Instant.parse("2026-12-26T00:00:00Z"));
        assertEquals("a@mail.ru", claims.getEmail());
        assertEquals(TokenUse.ACCESS, claims.getUse());
        assertEquals(Instant.parse("2026-12-26T00:00:00Z"), claims.getExpiresAt());
        TextValues.trimToNull("  ");
        TextValues.trimToNull(null);
        TextValues.trimToNull(" Ivan ");
        try {
            java.lang.reflect.Constructor<TextValues> constructor = TextValues.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            constructor.newInstance();
            throw new AssertionError("TextValues constructor must stay private");
        } catch (java.lang.reflect.InvocationTargetException exception) {
            assertInstanceOf(UnsupportedOperationException.class, exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(exception);
        }
        UserRestriction restriction = new UserRestriction(
                UUID.randomUUID(),
                UUID.randomUUID(),
                auth.common.enums.UserRestrictionType.LOGIN,
                "spam",
                null,
                Instant.parse("2026-12-26T00:00:00Z"),
                null
        );
        assertEquals("spam", UserRestrictionResponse.from(restriction).getReason());
        BuyerProfileEntity buyerProfile = BuyerProfileEntity.builder().id(UUID.randomUUID()).fullName("Ivan").phone("1").build();
        buyerProfile.setUser(new UserEntity());
        assertEquals("Ivan", buyerProfile.getFullName());
        SellerProfileEntity sellerProfile = SellerProfileEntity.builder().id(UUID.randomUUID()).companyName("Shop").inn("7701234567").build();
        sellerProfile.setUser(new UserEntity());
        assertEquals("Shop", sellerProfile.getCompanyName());

        LoginRequest login = new LoginRequest();
        login.setEmail("a@mail.ru");
        login.setPassword("password-1");
        RegisterBuyerRequest buyer = new RegisterBuyerRequest();
        buyer.setEmail("a@mail.ru");
        buyer.setPassword("password-1");
        buyer.setFullName("Ivan");
        buyer.setPhone("1");
        RegisterSellerRequest seller = new RegisterSellerRequest();
        seller.setEmail("shop@mail.ru");
        seller.setPassword("password-1");
        seller.setCompanyName("Shop");
        seller.setInn("7701234567");
        seller.setDescription("d");
        AccessTokenResponse token = new AccessTokenResponse();
        token.setAccessToken("a");
        AuthResponse auth = new AuthResponse();
        auth.setAccessToken("a");
        auth.setUser(null);
        ProblemResponse problem = new ProblemResponse();
        problem.setType("about:blank");
        problem.setTitle("Bad Request");
        problem.setStatus(400);
        problem.setDetail("bad");
        problem.setInstance("/x");
        problem.setTimestamp(Instant.parse("2026-12-26T00:00:00Z"));
        ValidationProblemResponse validation = new ValidationProblemResponse();
        validation.setType("about:blank");
        validation.setTitle("Bad Request");
        validation.setStatus(400);
        validation.setDetails(Map.of("email", "bad"));
        validation.setInstance("/x");
        validation.setTimestamp(Instant.parse("2026-12-26T00:00:00Z"));
        UserProfileResponse profile = new UserProfileResponse();
        profile.setId(UUID.randomUUID());
        profile.setEmail("a@mail.ru");
        profile.setRole(Role.BUYER);
        profile.setFullName("Ivan");
        profile.setPhone("1");
        profile.setTheme(ThemePreference.DARK);
        UpdateProfileRequest patch = new UpdateProfileRequest();
        patch.setFullName("Ivan");
        patch.setPhone("1");
        patch.setCompanyName("Shop");
        patch.setDescription("d");
        patch.setInn("7701234567");
        mapper.toPatch(patch);

        assertThrows(IllegalArgumentException.class, () -> new ValidationException((Map<String, String>) null));
        org.springframework.mock.web.MockHttpServletRequest http = new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/v1/admin/sellers");
        assertEquals(503, new auth.web.controller.AdminSellerExceptionHandler()
                .unavailable(http).getStatusCode().value());
        assertEquals(400, new auth.web.controller.AdminSellerExceptionHandler()
                .invalid(http).getStatusCode().value());

        UserModelRepository users = new UserModelRepository() {
            public Optional<UserModel> findById(UUID id) { return Optional.empty(); }
            public Optional<UserModel> findByEmail(String email) { return Optional.empty(); }
            public boolean existsByEmail(String email) { return false; }
            public UserModel save(UserModel user) { return user; }
        };
        PasswordEncoder encoder = new PasswordEncoder() {
            public String encode(CharSequence rawPassword) { return "h"; }
            public boolean matches(CharSequence rawPassword, String encodedPassword) { return false; }
        };
        TokenService tokens = new TokenService() {
            public TokenPair issue(UserModel user) { return new TokenPair("a", "r"); }
            public TokenClaims verify(String token, TokenUse expectedUse) { throw new UnsupportedOperationException(); }
        };
        new AuthenticationService(
                users, encoder, tokens, (IdGenerator) UUID::randomUUID,
                Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC),
                new EmailPolicy(), new PasswordPolicy(), new InnPolicy(), new UserProfileMapper()
        );
    }

    @Test
    @DisplayName("Сущности, UserModel и флаги профиля отдают все поля")
    void coversRemainingModelAndEntityMethods() {
        Instant now = Instant.parse("2026-12-26T00:00:00Z");
        UUID buyerId = UUID.randomUUID();
        UserModel buyer = UserModel.registerBuyer(buyerId, "buyer@mail.ru", "hash", "Ivan", "1", now);
        assertEquals(buyerId, buyer.getId());
        assertEquals("buyer@mail.ru", buyer.getEmail());
        assertEquals("hash", buyer.getPasswordHash());
        assertEquals(Role.BUYER, buyer.getRole());
        assertEquals("Ivan", buyer.getFullName());
        assertEquals("1", buyer.getPhone());
        assertEquals(null, buyer.getCompanyName());
        assertEquals(null, buyer.getInn());
        assertEquals(null, buyer.getDescription());
        assertEquals(null, buyer.getDepartment());
        assertEquals(ThemePreference.SYSTEM, buyer.getTheme());
        assertEquals(now, buyer.getCreatedAt());
        assertEquals(now, buyer.getUpdatedAt());
        assertEquals(buyer, UserModel.registerBuyer(buyerId, "other@mail.ru", "other", "Petr", "2", now.plusSeconds(1)));
        assertEquals(buyer.hashCode(), UserModel.registerBuyer(buyerId, "x@mail.ru", "h", "A", "9", now).hashCode());
        assertEquals(true, buyer.toString().contains("buyer@mail.ru"));
        UserModel seller = UserModel.registerSeller(UUID.randomUUID(), "seller@mail.ru", "hash", "Shop", "7701234567", "desc", now);
        assertEquals("Shop", seller.getCompanyName());
        assertEquals("7701234567", seller.getInn());
        assertEquals("desc", seller.getDescription());
        UserModel admin = UserModel.restore(UUID.randomUUID(), "admin@mail.ru", "hash", Role.ADMIN, null, null, null, null, null, "ops", now, now);
        assertEquals("ops", admin.getDepartment());

        UpdateProfileRequest patch = new UpdateProfileRequest();
        assertEquals(false, patch.isFullNameSpecified());
        assertEquals(false, patch.isPhoneSpecified());
        assertEquals(false, patch.isCompanyNameSpecified());
        assertEquals(false, patch.isDescriptionSpecified());
        assertEquals(false, patch.isInnSpecified());
        assertEquals(false, patch.isThemeSpecified());
        patch.setFullName("Ivan");
        patch.setPhone("1");
        patch.setCompanyName("Shop");
        patch.setDescription("d");
        patch.setInn("7701234567");
        patch.setTheme(ThemePreference.DARK);
        assertEquals("Ivan", patch.getFullName());
        assertEquals("1", patch.getPhone());
        assertEquals("Shop", patch.getCompanyName());
        assertEquals("d", patch.getDescription());
        assertEquals("7701234567", patch.getInn());
        assertEquals(ThemePreference.DARK, patch.getTheme());
        assertEquals(true, patch.isFullNameSpecified());
        assertEquals(true, patch.isPhoneSpecified());
        assertEquals(true, patch.isCompanyNameSpecified());
        assertEquals(true, patch.isDescriptionSpecified());
        assertEquals(true, patch.isInnSpecified());
        assertEquals(true, patch.isThemeSpecified());
        patch.setFullNameSpecified(true);
        patch.setPhoneSpecified(true);
        patch.setCompanyNameSpecified(true);
        patch.setDescriptionSpecified(true);
        patch.setInnSpecified(true);
        patch.setThemeSpecified(true);

        UserRestriction model = new UserRestriction(
                UUID.randomUUID(), buyerId, auth.common.enums.UserRestrictionType.LOGIN, "spam", buyerId, now, now.plusSeconds(10)
        );
        UserRestrictionResponse response = UserRestrictionResponse.from(model);
        UserRestrictionResponse same = response.copy(response.getId(), response.getType(), response.getReason(), response.getExpiresAt(), response.getCreatedBy(), response.getCreatedAt());
        assertEquals(response, same);
        assertEquals(response.hashCode(), same.hashCode());
        assertEquals(true, response.toString().contains("spam"));
        assertEquals(response.getId(), response.component1());
        assertEquals(response.getType(), response.component2());
        assertEquals("spam", response.component3());
        assertEquals(now.plusSeconds(10), response.component4());
        assertEquals(buyerId, response.component5());
        assertEquals(now, response.component6());
        assertEquals(true, model.isActiveAt(now));
        assertEquals(false, model.copy(model.getId(), model.getUserId(), model.getType(), model.getReason(), model.getCreatedBy(), model.getCreatedAt(), now).isActiveAt(now));

        UserEntity user = new UserEntity(
                buyerId, "buyer@mail.ru", "hash", Role.BUYER, "ops", ThemePreference.LIGHT, null, null, now, now, true
        );
        assertEquals("buyer@mail.ru", user.getEmail());
        assertEquals("hash", user.getPasswordHash());
        assertEquals(Role.BUYER, user.getRole());
        assertEquals("ops", user.getDepartment());
        assertEquals(ThemePreference.LIGHT, user.getTheme());
        assertEquals(now, user.getCreatedAt());
        assertEquals(now, user.getUpdatedAt());
        user.setEmail("b@mail.ru");
        user.setPasswordHash("h2");
        user.setRole(Role.SELLER);
        user.setDepartment("sales");
        user.setTheme(ThemePreference.DARK);
        user.setCreatedAt(now.plusSeconds(1));
        user.setUpdatedAt(now.plusSeconds(2));
        BuyerProfileEntity buyerProfile = new BuyerProfileEntity(UUID.randomUUID(), user, "Ivan", "1", now, now);
        assertEquals("Ivan", buyerProfile.getFullName());
        assertEquals("1", buyerProfile.getPhone());
        assertEquals(now, buyerProfile.getCreatedAt());
        assertEquals(now, buyerProfile.getUpdatedAt());
        assertEquals(user, buyerProfile.getUser());
        buyerProfile.setFullName("Petr");
        buyerProfile.setPhone("2");
        buyerProfile.setCreatedAt(now.plusSeconds(1));
        buyerProfile.setUpdatedAt(now.plusSeconds(2));
        SellerProfileEntity sellerProfile = new SellerProfileEntity(UUID.randomUUID(), user, "Shop", "7701234567", "desc", now, now);
        assertEquals("Shop", sellerProfile.getCompanyName());
        assertEquals("7701234567", sellerProfile.getInn());
        assertEquals("desc", sellerProfile.getDescription());
        assertEquals(now, sellerProfile.getCreatedAt());
        assertEquals(now, sellerProfile.getUpdatedAt());
        assertEquals(user, sellerProfile.getUser());
        sellerProfile.setId(sellerProfile.getId());
        sellerProfile.setUser(user);
        sellerProfile.setCompanyName("New");
        sellerProfile.setInn("7701234568");
        sellerProfile.setDescription("next");
        sellerProfile.setCreatedAt(now.plusSeconds(1));
        sellerProfile.setUpdatedAt(now.plusSeconds(2));
        user.setBuyerProfile(buyerProfile);
        user.setSellerProfile(sellerProfile);
        assertEquals(buyerProfile, user.getBuyerProfile());
        assertEquals(sellerProfile, user.getSellerProfile());
    }
}
