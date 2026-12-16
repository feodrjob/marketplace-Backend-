package auth.infrastructure.persistence.repository;

import auth.domain.repository.RevokedSessionRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class PostgresRevokedSessionRepository implements RevokedSessionRepository {

    private final JdbcTemplate jdbc;

    public PostgresRevokedSessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean isRevoked(UUID sessionId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM auth.revoked_sessions WHERE session_id = ?)
                """, Boolean.class, sessionId));
    }

    @Override
    public void revoke(UUID sessionId) {
        jdbc.update("""
                INSERT INTO auth.revoked_sessions (session_id) VALUES (?)
                ON CONFLICT (session_id) DO NOTHING
                """, sessionId);
    }
}
