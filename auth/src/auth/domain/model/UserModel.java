package auth.domain.model;

import auth.common.enums.Role;
import auth.common.enums.ThemePreference;
import auth.exception.ProfileUpdateNotAllowedException;
import auth.exception.ValidationException;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Getter
@EqualsAndHashCode(of = "id")
@ToString(of = {"id", "email", "role"})
public final class UserModel {

    private final UUID id;
    private final String email;
    private final String passwordHash;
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

    private UserModel(
            UUID id,
            String email,
            String passwordHash,
            Role role,
            String fullName,
            String phone,
            String companyName,
            String inn,
            String description,
            String department,
            ThemePreference theme,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = Objects.requireNonNull(id, "id");
        this.email = requireText(email, "email");
        this.passwordHash = requireText(passwordHash, "passwordHash");
        this.role = Objects.requireNonNull(role, "role");
        if (fullName != null && fullName.length() > 255) {
            throw new ValidationException("fullName", "Имя должно содержать не более 255 символов");
        }
        this.fullName = fullName;
        this.phone = phone;
        this.companyName = companyName;
        this.inn = inn;
        this.description = description;
        this.department = department;
        this.theme = theme == null ? ThemePreference.SYSTEM : theme;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        checkRoleFields();
    }

    public static UserModel registerBuyer(
            UUID id,
            String email,
            String passwordHash,
            String fullName,
            String phone,
            Instant now
    ) {
        return new UserModel(
                id,
                email,
                passwordHash,
                Role.BUYER,
                fullName,
                phone,
                null,
                null,
                null,
                null,
                ThemePreference.SYSTEM,
                now,
                now
        );
    }

    public static UserModel registerSeller(
            UUID id,
            String email,
            String passwordHash,
            String companyName,
            String inn,
            String description,
            Instant now
    ) {
        return new UserModel(
                id,
                email,
                passwordHash,
                Role.SELLER,
                null,
                null,
                companyName,
                inn,
                description,
                null,
                ThemePreference.SYSTEM,
                now,
                now
        );
    }

    // Сборка записи, которая уже прошла регистрацию или служебную миграцию.
    public static UserModel restore(
            UUID id,
            String email,
            String passwordHash,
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
        return restore(id, email, passwordHash, role, fullName, phone, companyName, inn, description, department, ThemePreference.SYSTEM, createdAt, updatedAt);
    }

    public static UserModel restore(
            UUID id,
            String email,
            String passwordHash,
            Role role,
            String fullName,
            String phone,
            String companyName,
            String inn,
            String description,
            String department,
            ThemePreference theme,
            Instant createdAt,
            Instant updatedAt
    ) {
        return new UserModel(
                id,
                email,
                passwordHash,
                role,
                fullName,
                phone,
                companyName,
                inn,
                description,
                department,
                theme,
                createdAt,
                updatedAt
        );
    }

    public UserModel apply(ProfilePatch patch, Instant now) {
        Objects.requireNonNull(patch, "patch");
        Objects.requireNonNull(now, "now");
        return switch (role) {
            case BUYER -> applyBuyer(patch, now);
            case SELLER -> applySeller(patch, now);
            case ADMIN -> applyAdmin(patch, now);
        };
    }

    private UserModel applyBuyer(ProfilePatch patch, Instant now) {
        String buyerOnly = "Buyer can only change name and phone";
        Map<String, String> rejected = new LinkedHashMap<>();
        if (patch.isCompanyNameSpecified()) {
            rejected.put("companyName", buyerOnly);
        }
        if (patch.isDescriptionSpecified()) {
            rejected.put("description", buyerOnly);
        }
        if (patch.isInnSpecified()) {
            rejected.put("inn", buyerOnly);
        }
        rejectIfAny(rejected);
        String newName = patch.isFullNameSpecified() ? TextValues.trimToNull(patch.getFullName()) : fullName;
        String newPhone = patch.isPhoneSpecified() ? TextValues.trimToNull(patch.getPhone()) : phone;
        ThemePreference newTheme = resolveTheme(patch);
        if (Objects.equals(newName, fullName) && Objects.equals(newPhone, phone) && Objects.equals(newTheme, theme)) {
            return this;
        }
        return copy(newName, newPhone, companyName, inn, description, newTheme, now);
    }

    private UserModel applySeller(ProfilePatch patch, Instant now) {
        String sellerOnly = "Seller can only change company name and description";
        Map<String, String> rejected = new LinkedHashMap<>();
        if (patch.isFullNameSpecified()) {
            rejected.put("fullName", sellerOnly);
        }
        if (patch.isPhoneSpecified()) {
            rejected.put("phone", sellerOnly);
        }
        if (patch.isInnSpecified()) {
            String requested = TextValues.trimToNull(patch.getInn());
            if (!inn.equals(requested)) {
                rejected.put("inn", "INN cannot be changed after registration");
            }
        }
        rejectIfAny(rejected);
        String newCompany = companyName;
        if (patch.isCompanyNameSpecified()) {
            newCompany = TextValues.trimToNull(patch.getCompanyName());
            if (newCompany == null) {
                throw new ValidationException("companyName", "Company name cannot be empty");
            }
        }
        String newDescription = description;
        if (patch.isDescriptionSpecified()) {
            newDescription = TextValues.trimToNull(patch.getDescription());
        }
        ThemePreference newTheme = resolveTheme(patch);
        if (Objects.equals(newCompany, companyName) && Objects.equals(newDescription, description) && Objects.equals(newTheme, theme)) {
            return this;
        }
        return copy(fullName, phone, newCompany, inn, newDescription, newTheme, now);
    }

    private UserModel applyAdmin(ProfilePatch patch, Instant now) {
        String adminLocked = "Admin profile cannot be changed through this scenario";
        Map<String, String> rejected = new LinkedHashMap<>();
        if (patch.isFullNameSpecified()) {
            rejected.put("fullName", adminLocked);
        }
        if (patch.isPhoneSpecified()) {
            rejected.put("phone", adminLocked);
        }
        if (patch.isCompanyNameSpecified()) {
            rejected.put("companyName", adminLocked);
        }
        if (patch.isDescriptionSpecified()) {
            rejected.put("description", adminLocked);
        }
        if (patch.isInnSpecified()) {
            rejected.put("inn", adminLocked);
        }
        rejectIfAny(rejected);
        ThemePreference newTheme = resolveTheme(patch);
        if (Objects.equals(newTheme, theme)) {
            return this;
        }
        return copy(fullName, phone, companyName, inn, description, newTheme, now);
    }

    private ThemePreference resolveTheme(ProfilePatch patch) {
        if (!patch.isThemeSpecified()) {
            return theme;
        }
        if (patch.getTheme() == null) {
            throw new ValidationException("theme", "Theme must be LIGHT, DARK or SYSTEM");
        }
        return patch.getTheme();
    }

    private UserModel copy(
            String newFullName,
            String newPhone,
            String newCompanyName,
            String newInn,
            String newDescription,
            ThemePreference newTheme,
            Instant now
    ) {
        return new UserModel(
                id,
                email,
                passwordHash,
                role,
                newFullName,
                newPhone,
                newCompanyName,
                newInn,
                newDescription,
                department,
                newTheme,
                createdAt,
                now
        );
    }

    private void checkRoleFields() {
        switch (role) {
            case BUYER -> {
                requireAbsent(companyName, "companyName");
                requireAbsent(inn, "inn");
                requireAbsent(description, "description");
                requireAbsent(department, "department");
            }
            case SELLER -> {
                requirePresent(companyName, "companyName");
                requirePresent(inn, "inn");
                requireAbsent(fullName, "fullName");
                requireAbsent(phone, "phone");
                requireAbsent(department, "department");
            }
            case ADMIN -> {
                requireAbsent(fullName, "fullName");
                requireAbsent(phone, "phone");
                requireAbsent(companyName, "companyName");
                requireAbsent(inn, "inn");
                requireAbsent(description, "description");
            }
            default -> throw new IllegalArgumentException("Unknown role");
        }
    }

    private static void rejectIfAny(Map<String, String> rejected) {
        if (!rejected.isEmpty()) {
            throw new ProfileUpdateNotAllowedException(rejected);
        }
    }

    private static void requireAbsent(String value, String field) {
        if (value != null) {
            throw new IllegalArgumentException("Field " + field + " does not belong to this role");
        }
    }

    private static void requirePresent(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Field " + field + " is required for this role");
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Field " + field + " is required");
        }
        return value;
    }
}
