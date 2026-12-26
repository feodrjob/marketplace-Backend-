package auth.domain.service;

import auth.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EmailPolicyTest {

    private final EmailPolicy policy = new EmailPolicy();

    @Test
    @DisplayName("Нормализует email и отвергает пустые и кривые значения")
    void normalizesAndRejectsInvalidEmails() {
        assertEquals("buyer@mail.ru", policy.normalize("  Buyer@Mail.RU "));
        assertThrows(ValidationException.class, () -> policy.normalize(null));
        assertThrows(ValidationException.class, () -> policy.normalize("  "));
        assertThrows(ValidationException.class, () -> policy.normalize("bad mail@x.ru"));
        assertThrows(ValidationException.class, () -> policy.normalize("nouser"));
        assertThrows(ValidationException.class, () -> policy.normalize("@mail.ru"));
        assertThrows(ValidationException.class, () -> policy.normalize("a@b@c.ru"));
        assertThrows(ValidationException.class, () -> policy.normalize("user@localhost"));
        assertThrows(ValidationException.class, () -> policy.normalize("user@.ru"));
        assertThrows(ValidationException.class, () -> policy.normalize("user@mail."));
    }
}
