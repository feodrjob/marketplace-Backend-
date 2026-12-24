package auth.domain.service;

import auth.exception.ValidationException;
import java.nio.charset.StandardCharsets;

public final class PasswordPolicy {

    public void check(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new ValidationException("password", "Password is required");
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ValidationException("password", "Пароль должен занимать не более 72 байт в UTF-8");
        }
    }
}
