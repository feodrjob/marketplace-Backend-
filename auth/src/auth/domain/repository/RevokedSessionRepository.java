package auth.domain.repository;

import java.util.UUID;

public interface RevokedSessionRepository {

    boolean isRevoked(UUID sessionId);

    void revoke(UUID sessionId);
}
