package auth.web.dto.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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
public class RegisterBuyerRequest {

    @NotBlank(message = "Email is required")
    @Email(message = "Invalid email format")
    private String email;

    @NotBlank(message = "Password is required")
    @Size(min = 8, max = 72, message = "Пароль должен содержать от 8 до 72 символов и занимать не более 72 байт в UTF-8")
    @Pattern(regexp = "^\\S+$", message = "Password must not contain whitespace")
    private String password;

    @Size(max = 255, message = "Имя должно содержать не более 255 символов")
    private String fullName;

    private String phone;
}
