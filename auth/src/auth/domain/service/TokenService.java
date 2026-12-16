package auth.domain.service;

import auth.domain.model.TokenClaims;
import auth.domain.model.TokenPair;
import auth.domain.model.TokenUse;
import auth.domain.model.UserModel;

import java.util.UUID;

public interface TokenService {

    TokenPair issue(UserModel user);

    TokenPair issue(UserModel user, UUID sessionId);

    TokenClaims verify(String token, TokenUse expectedUse);
}
