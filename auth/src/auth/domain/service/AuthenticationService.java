package auth.domain.service;

import auth.domain.mapper.UserProfileMapper;
import auth.domain.model.AuthSession;
import auth.domain.model.LogoutCommand;
import auth.domain.model.RefreshSessionCommand;
import auth.domain.model.RegisterBuyerCommand;
import auth.domain.model.RegisterSellerCommand;
import auth.domain.model.SignInCommand;
import auth.domain.model.TextValues;
import auth.domain.model.TokenClaims;
import auth.domain.model.TokenPair;
import auth.domain.model.TokenUse;
import auth.domain.model.UserModel;
import auth.domain.repository.RevokedSessionRepository;
import auth.domain.repository.UserModelRepository;
import auth.exception.EmailAlreadyUsedException;
import auth.exception.InvalidCredentialsException;
import auth.exception.InvalidTokenException;
import auth.exception.UserNotFoundException;
import auth.exception.ValidationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

public final class AuthenticationService {

    private static final String DUPLICATE_EMAIL = "User with this email is already registered";
    private static final String BAD_CREDENTIALS = "Invalid email or password";
    private static final String BLANK_COMPANY = "Company name is required";
    private static final String INVALID_SESSION = "Session is invalid or expired";

    private static final String TIMING_EQUALIZER = "timing-equalizer";

    private final UserModelRepository users;
    private final RevokedSessionRepository revokedSessions;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final EmailPolicy emailPolicy;
    private final PasswordPolicy passwordPolicy;
    private final InnPolicy innPolicy;
    private final UserProfileMapper profiles;
    private final String rejectionHash;

    public AuthenticationService(
            UserModelRepository users,
            PasswordEncoder passwordEncoder,
            TokenService tokenService,
            IdGenerator idGenerator,
            Clock clock,
            EmailPolicy emailPolicy,
            PasswordPolicy passwordPolicy,
            InnPolicy innPolicy,
            UserProfileMapper profiles,
            RevokedSessionRepository revokedSessions
    ) {
        this.users = Objects.requireNonNull(users, "users");
        this.revokedSessions = Objects.requireNonNull(revokedSessions, "revokedSessions");
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder");
        this.tokenService = Objects.requireNonNull(tokenService, "tokenService");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.emailPolicy = Objects.requireNonNull(emailPolicy, "emailPolicy");
        this.passwordPolicy = Objects.requireNonNull(passwordPolicy, "passwordPolicy");
        this.innPolicy = Objects.requireNonNull(innPolicy, "innPolicy");
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.rejectionHash = passwordEncoder.encode(TIMING_EQUALIZER);
    }

    // Регистрация покупателя
    public AuthSession registerBuyer(RegisterBuyerCommand command) {
        Objects.requireNonNull(command, "command");
        String email = emailPolicy.normalize(command.getEmail());
        passwordPolicy.check(command.getPassword());
        ensureEmailIsFree(email);
        UserModel user = UserModel.registerBuyer(
                idGenerator.nextId(),
                email,
                passwordEncoder.encode(command.getPassword()),
                TextValues.trimToNull(command.getFullName()),
                TextValues.trimToNull(command.getPhone()),
                clock.instant()
        );
        return openSession(users.save(user));
    }

    // Регистрация продавца
    public AuthSession registerSeller(RegisterSellerCommand command) {
        Objects.requireNonNull(command, "command");
        String email = emailPolicy.normalize(command.getEmail());
        passwordPolicy.check(command.getPassword());
        String companyName = TextValues.trimToNull(command.getCompanyName());
        if (companyName == null) {
            throw new ValidationException("companyName", BLANK_COMPANY);
        }
        String inn = innPolicy.canonicalize(command.getInn());
        ensureEmailIsFree(email);
        UserModel user = UserModel.registerSeller(
                idGenerator.nextId(),
                email,
                passwordEncoder.encode(command.getPassword()),
                companyName,
                inn,
                TextValues.trimToNull(command.getDescription()),
                clock.instant()
        );
        return openSession(users.save(user));
    }

    // Вход
    public AuthSession signIn(SignInCommand command) {
        Objects.requireNonNull(command, "command");
        passwordPolicy.check(command.getPassword());
        String email = emailPolicy.normalize(command.getEmail());
        UserModel user = users.findByEmail(email).orElse(null);
        String hash = user == null ? rejectionHash : user.getPasswordHash();
        boolean passwordMatches = passwordEncoder.matches(command.getPassword(), hash);
        if (user == null || !passwordMatches) {
            throw new InvalidCredentialsException(BAD_CREDENTIALS);
        }
        return openSession(user);
    }

    //Новая пара токенов по refresh
    public AuthSession refresh(RefreshSessionCommand command) {
        Objects.requireNonNull(command, "command");
        TokenClaims claims = tokenService.verify(command.getRefreshToken(), TokenUse.REFRESH);
        UUID sessionId = claims.getSessionId();
        if (sessionId == null) {
            throw new InvalidTokenException(INVALID_SESSION);
        }
        UserModel user = users.findById(claims.getUserId())
                .orElseThrow(() -> new UserNotFoundException(INVALID_SESSION));
        TokenPair tokens = tokenService.issue(user, sessionId);
        // Проверяем отзыв после выпуска и до возврата пары клиенту.
        if (revokedSessions.isRevoked(sessionId)) {
            throw new InvalidTokenException(INVALID_SESSION);
        }
        return toSession(user, tokens);
    }

    // Выход
    public void logout(LogoutCommand command) {
        Objects.requireNonNull(command, "command");
        TokenClaims claims = tokenService.verify(command.getAccessToken(), TokenUse.ACCESS);
        UUID sessionId = claims.getSessionId();
        if (sessionId != null) {
            revokedSessions.revoke(sessionId);
        }
    }

    private void ensureEmailIsFree(String email) {
        if (users.existsByEmail(email)) {
            throw new EmailAlreadyUsedException(DUPLICATE_EMAIL);
        }
    }

    private AuthSession openSession(UserModel user) {
        return toSession(user, tokenService.issue(user));
    }

    private AuthSession toSession(UserModel user, TokenPair tokens) {
        return new AuthSession(tokens.getAccessToken(), tokens.getRefreshToken(), profiles.toProfile(user));
    }
}
