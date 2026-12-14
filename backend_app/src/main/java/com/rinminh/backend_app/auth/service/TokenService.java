package com.rinminh.backend_app.auth.service;

import com.rinminh.backend_app.auth.dto.response.TokenResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import com.rinminh.backend_app.common.exception.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

@Service
public class TokenService {
    private final JwtEncoder encoder;
    private final Clock clock;
    private final AuthProperties properties;
    public TokenService(JwtEncoder encoder, Clock clock, AuthProperties properties) {
        this.encoder = encoder; this.clock = clock; this.properties = properties;
    }

    public TokenResponse issue(Long userId, String sessionId, Instant sessionExpiresAt, String refreshToken) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiry = now.plusSeconds(properties.accessTokenTtlSeconds());
        if (expiry.isAfter(sessionExpiresAt)) expiry = sessionExpiresAt.truncatedTo(ChronoUnit.SECONDS);
        if (!expiry.isAfter(now)) throw ApiException.unauthorized("SESSION_EXPIRED");
        var claims = JwtClaimsSet.builder().issuer(properties.issuer()).audience(List.of(properties.audience()))
                .subject(userId.toString()).claim("sid", sessionId).issuedAt(now).expiresAt(expiry)
                .id(UUID.randomUUID().toString()).build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new TokenResponse(token, refreshToken, "Bearer", expiry.getEpochSecond() - now.getEpochSecond(), sessionExpiresAt);
    }
}
