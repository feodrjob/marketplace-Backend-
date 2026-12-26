package auth.domain.service;

import auth.domain.model.TokenSettings;
import auth.domain.model.TokenUse;
import auth.domain.model.UserModel;
import auth.exception.InvalidTokenException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtTokenServiceCoverageTest {

    @Test
    @DisplayName("JWT отвергает пустой, чужой и перепутанный токен")
    void rejectsBlankForeignAndSwappedTokens() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC);
        byte[] secret = "marketplace-auth-default-secret-key-for-development-32bytes!".getBytes();
        JwtTokenService tokens = new JwtTokenService(TokenSettings.marketplaceDefaults(secret), clock, UUID::randomUUID);
        UserModel buyer = UserModel.registerBuyer(UUID.randomUUID(), "b@mail.ru", "hash", "Ivan", null, clock.instant());
        var pair = tokens.issue(buyer);
        assertEquals(buyer.getId(), tokens.verify(pair.getAccessToken(), TokenUse.ACCESS).getUserId());
        assertThrows(InvalidTokenException.class, () -> tokens.verify(" ", TokenUse.ACCESS));
        assertThrows(InvalidTokenException.class, () -> tokens.verify(null, TokenUse.ACCESS));
        assertThrows(InvalidTokenException.class, () -> tokens.verify(pair.getRefreshToken(), TokenUse.ACCESS));
        assertThrows(InvalidTokenException.class, () -> tokens.verify("not-a-jwt", TokenUse.ACCESS));
        JwtTokenService other = new JwtTokenService(
                TokenSettings.marketplaceDefaults("another-secret-key-for-development-at-least-32bytes!".getBytes()),
                clock,
                UUID::randomUUID
        );
        assertThrows(InvalidTokenException.class, () -> other.verify(pair.getAccessToken(), TokenUse.ACCESS));
        assertThrows(NullPointerException.class, () -> tokens.issue(null));
        assertThrows(NullPointerException.class, () -> tokens.verify(pair.getAccessToken(), null));

        String missingClaims = io.jsonwebtoken.Jwts.builder()
                .subject(buyer.getId().toString())
                .issuer(TokenSettings.ISSUER)
                .claim("token_use", "ACCESS")
                .expiration(java.util.Date.from(clock.instant().plusSeconds(60)))
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(secret))
                .compact();
        assertThrows(InvalidTokenException.class, () -> tokens.verify(missingClaims, TokenUse.ACCESS));
        String missingUse = io.jsonwebtoken.Jwts.builder()
                .subject(buyer.getId().toString())
                .issuer(TokenSettings.ISSUER)
                .claim("email", buyer.getEmail())
                .claim("role", buyer.getRole().authority())
                .expiration(java.util.Date.from(clock.instant().plusSeconds(60)))
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(secret))
                .compact();
        assertThrows(InvalidTokenException.class, () -> tokens.verify(missingUse, TokenUse.ACCESS));
    }
}
