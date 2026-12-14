package com.rinminh.backend_app.auth.dto.request;

import jakarta.validation.constraints.*;
import java.util.Locale;
import org.hibernate.validator.constraints.CodePointLength;

public record RegisterRequest(
        @NotBlank @CodePointLength(max = 100) String displayName,
        @NotBlank @Email @CodePointLength(max = 254) String email,
        @NotNull @PasswordPolicy String password) {
    public RegisterRequest {
        displayName = displayName == null ? null : displayName.trim();
        email = email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
    @Override public String toString() { return "RegisterRequest[redacted]"; }
}
