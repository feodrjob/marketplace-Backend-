package auth.web.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import auth.web.dto.user.UserProfileResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(requiredProperties = {"accessToken", "user"})
public class AuthResponse {

    private String accessToken;
    private UserProfileResponse user;
}
