package auth.domain.model;

import auth.common.enums.Role;
import auth.common.enums.ThemePreference;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.time.Instant;
import java.util.UUID;

// GET /users/me
@Getter
@RequiredArgsConstructor
public final class UserProfile {

    private final UUID id;
    private final String email;
    private final Role role;
    private final String fullName;
    private final String phone;
    private final String companyName;
    private final String inn;
    private final String description;
    private final String department;
    private final ThemePreference theme;
    private final Instant createdAt;
    private final Instant updatedAt;

    public UserProfile(
            UUID id,
            String email,
            Role role,
            String fullName,
            String phone,
            String companyName,
            String inn,
            String description,
            String department,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(id, email, role, fullName, phone, companyName, inn, description, department, ThemePreference.SYSTEM, createdAt, updatedAt);
    }
}
