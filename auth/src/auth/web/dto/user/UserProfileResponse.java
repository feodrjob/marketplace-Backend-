package auth.web.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;
import auth.common.enums.Role;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "UserProfile", requiredProperties = {"id", "email", "role", "createdAt", "updatedAt"})
public class UserProfileResponse {

    private UUID id;
    @Schema(format = "email")
    private String email;
    private Role role;
    @Schema(types = {"string", "null"})
    private String fullName;
    @Schema(types = {"string", "null"})
    private String phone;
    @Schema(types = {"string", "null"}, description = "Заполнено только для SELLER.")
    private String companyName;
    @Schema(types = {"string", "null"}, description = "Заполнено только для SELLER.")
    private String inn;
    @Schema(types = {"string", "null"})
    private String description;
    @Schema(types = {"string", "null"})
    private String department;
    private Instant createdAt;
    private Instant updatedAt;
}
