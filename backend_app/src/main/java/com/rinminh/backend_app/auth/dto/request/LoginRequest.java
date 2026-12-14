package com.rinminh.backend_app.auth.dto.request;

import jakarta.validation.constraints.*;
import java.util.Locale;
import org.hibernate.validator.constraints.CodePointLength;

public record LoginRequest(@NotBlank @Email @CodePointLength(max = 254) String email,
                           @NotNull @Size(min = 1) String password) {
    public LoginRequest { email = email == null ? null : email.trim().toLowerCase(Locale.ROOT); }
    @Override public String toString() { return "LoginRequest[redacted]"; }
}
