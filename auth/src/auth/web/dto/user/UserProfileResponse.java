package auth.web.dto.user;

import auth.common.enums.AccountStatus;
import auth.common.enums.Role;
import auth.common.enums.ThemePreference;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserProfileResponse {

    private UUID id;
    private String email;
    private Role role;
    private String fullName;
    private String phone;
    private String companyName;
    private String inn;
    private String description;
    private String department;
    @Builder.Default
    private ThemePreference theme = ThemePreference.SYSTEM;
    @Builder.Default
    private AccountStatus status = AccountStatus.ACTIVE;
    @Builder.Default
    private List<UserRestrictionResponse> restrictions = List.of();
    private Instant createdAt;
    private Instant updatedAt;
}
