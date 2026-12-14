package com.rinminh.backend_app.common.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jose.proc.SecurityContext;
import com.rinminh.backend_app.auth.service.AuthProperties;
import java.time.Clock;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;

@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class AuthConfig {
    @Bean Clock applicationClock() { return Clock.systemUTC(); }

    @Bean
    SecretKey jwtSecretKey(AuthProperties properties) {
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(properties.jwtSecretBase64()); }
        catch (Exception exception) { throw new IllegalStateException("JWT_SECRET_BASE64 must encode at least 32 random bytes."); }
        if (bytes.length < 32) throw new IllegalStateException("JWT_SECRET_BASE64 must encode at least 32 random bytes.");
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean PasswordEncoder passwordEncoder(AuthProperties properties) { return new BCryptPasswordEncoder(properties.bcryptCost()); }

    @Bean JwtEncoder jwtEncoder(SecretKey key) { return new NimbusJwtEncoder(new ImmutableSecret<SecurityContext>(key)); }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key, AuthProperties properties, Clock clock) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(jwt -> validate(jwt, properties, clock));
        return decoder;
    }

    private OAuth2TokenValidatorResult validate(Jwt jwt, AuthProperties p, Clock clock) {
        try {
            if (!p.issuer().equals(jwt.getClaimAsString("iss")) || !jwt.getAudience().contains(p.audience())
                    || jwt.getIssuedAt() == null || jwt.getExpiresAt() == null
                    || !jwt.getExpiresAt().isAfter(jwt.getIssuedAt())
                    || jwt.getIssuedAt().isAfter(clock.instant().plusSeconds(p.clockSkewSeconds()))
                    || (jwt.getNotBefore() != null && jwt.getNotBefore().isAfter(clock.instant().plusSeconds(p.clockSkewSeconds())))
                    || !jwt.getSubject().matches("[1-9][0-9]{0,18}") || Long.parseLong(jwt.getSubject()) <= 0
                    || !canonicalUuid(jwt.getClaimAsString("sid")) || !canonicalUuid(jwt.getId())) {
                return invalid("INVALID_TOKEN");
            }
            if (!clock.instant().minusSeconds(p.clockSkewSeconds()).isBefore(jwt.getExpiresAt())) return invalid("TOKEN_EXPIRED");
            return OAuth2TokenValidatorResult.success();
        } catch (RuntimeException exception) { return invalid("INVALID_TOKEN"); }
    }

    private boolean canonicalUuid(String value) {
        return value != null && value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    }

    private OAuth2TokenValidatorResult invalid(String code) { return OAuth2TokenValidatorResult.failure(new OAuth2Error(code)); }
}
