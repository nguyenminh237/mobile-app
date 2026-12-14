package com.rinminh.backend_app.common.config;

import com.rinminh.backend_app.auth.service.AuthProperties;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AuthConfigTest {
    private AuthProperties properties(String secret) {
        return new AuthProperties(secret, "issuer", "audience", 900, 604800, 30, 12, 5, 30, 5, 100);
    }

    @Test
    void productionSecretMustBeBase64AndAtLeast32Bytes() {
        for (String invalid : new String[]{"", "not-base64!", Base64.getEncoder().encodeToString(new byte[31])}) {
            assertThatThrownBy(() -> new AuthConfig().jwtSecretKey(properties(invalid)))
                    .isInstanceOf(IllegalStateException.class).hasMessage("JWT_SECRET_BASE64 must encode at least 32 random bytes.");
        }
        assertThat(new AuthConfig().jwtSecretKey(properties(Base64.getEncoder().encodeToString(new byte[32]))).getEncoded()).hasSize(32);
    }
}
