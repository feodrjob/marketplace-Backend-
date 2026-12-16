package auth.domain.service;

import auth.common.enums.Role;
import auth.domain.model.TokenClaims;
import auth.domain.model.TokenPair;
import auth.domain.model.TokenSettings;
import auth.domain.model.TokenUse;
import auth.domain.model.UserModel;
import auth.exception.InvalidTokenException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;

// JWT с HMAC. Access и refresh отличаются claim и сроком жизни
public final class JwtTokenService implements TokenService {

    static final String CLAIM_ROLE = "role";
    static final String CLAIM_EMAIL = "email";
    static final String CLAIM_USE = "token_use";
    private static final String CLAIM_SESSION_ID = "sid";

    private final TokenSettings settings;
    private final Clock clock;
    private final IdGenerator idGenerator;
    private final SecretKey key;
    private final io.jsonwebtoken.JwtParser parser;

    public JwtTokenService(TokenSettings settings, Clock clock, IdGenerator idGenerator) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.key = io.jsonwebtoken.security.Keys.hmacShaKeyFor(settings.copySecret());
        this.parser = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(settings.getIssuer())
                .clock(() -> Date.from(clock.instant()))
                .build();
    }

    @Override
    public TokenPair issue(UserModel user) {
        return issue(user, idGenerator.nextId());
    }

    @Override
    public TokenPair issue(UserModel user, UUID sessionId) {
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(sessionId, "sessionId");
        Instant now = clock.instant();
        String access = compact(user, sessionId, TokenUse.ACCESS, now, settings.getAccessTtl());
        String refresh = compact(user, sessionId, TokenUse.REFRESH, now, settings.getRefreshTtl());
        return new TokenPair(access, refresh);
    }

    @Override
    public TokenClaims verify(String token, TokenUse expectedUse) {
        Objects.requireNonNull(expectedUse, "expectedUse");
        if (token == null || token.isBlank()) {
            throw new InvalidTokenException("Active access token required");
        }
        try {
            Claims claims = parser.parseSignedClaims(token.trim()).getPayload();
            TokenUse actualUse = readUse(claims);
            if (actualUse != expectedUse) {
                throw new InvalidTokenException("Session is invalid or expired");
            }
            String subject = claims.getSubject();
            String email = claims.get(CLAIM_EMAIL, String.class);
            String role = claims.get(CLAIM_ROLE, String.class);
            String sessionId = claims.get(CLAIM_SESSION_ID, String.class);
            if (subject == null || email == null || role == null || claims.getExpiration() == null) {
                throw new InvalidTokenException("Session is invalid or expired");
            }
            return new TokenClaims(
                    UUID.fromString(subject),
                    email,
                    Role.fromAuthority(role),
                    actualUse,
                    claims.getExpiration().toInstant(),
                    sessionId == null ? null : UUID.fromString(sessionId)
            );
        } catch (InvalidTokenException exception) {
            throw exception;
        } catch (JwtException | IllegalArgumentException exception) {
            throw new InvalidTokenException("Session is invalid or expired");
        }
    }

    private String compact(UserModel user, UUID sessionId, TokenUse use, Instant issuedAt, java.time.Duration ttl) {
        return Jwts.builder()
                .id(idGenerator.nextId().toString())
                .subject(user.getId().toString())
                .issuer(settings.getIssuer())
                .claim(CLAIM_ROLE, user.getRole().authority())
                .claim(CLAIM_EMAIL, user.getEmail())
                .claim(CLAIM_USE, use.name())
                .claim(CLAIM_SESSION_ID, sessionId.toString())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(issuedAt.plus(ttl)))
                .signWith(key)
                .compact();
    }

    private static TokenUse readUse(Claims claims) {
        String rawUse = claims.get(CLAIM_USE, String.class);
        if (rawUse == null) {
            throw new InvalidTokenException("Session is invalid or expired");
        }
        return TokenUse.valueOf(rawUse);
    }
}
