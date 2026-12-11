package dev.whiteboard.security;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

@Component
class AccessTokens {

    private static final String ISSUER = "time-travel-whiteboard";
    private static final String AUDIENCE = "whiteboard-api";
    private final NimbusJwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final Duration lifetime;

    AccessTokens(@Value("${whiteboard.auth.jwt-key:}") String key,
            @Value("${whiteboard.auth.require-shared-key:false}") boolean requireSharedKey,
            @Value("${whiteboard.auth.access-seconds:600}") long accessSeconds) {
        if (accessSeconds <= 0) {
            throw new IllegalArgumentException("Access token lifetime must be positive");
        }
        lifetime = Duration.ofSeconds(accessSeconds);
        byte[] bytes;
        if (key.isBlank()) {
            if (requireSharedKey) {
                throw new IllegalArgumentException("Configure WHITEBOARD_AUTH_JWT_KEY for shared JWT validation");
            }
            bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
        } else {
            bytes = Base64.getDecoder().decode(key);
        }
        if (bytes.length < 32) {
            throw new IllegalArgumentException("JWT signing key must contain at least 32 random bytes");
        }
        var secret = new SecretKeySpec(bytes, "HmacSHA256");
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(secret));
        decoder = NimbusJwtDecoder.withSecretKey(secret).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(ISSUER),
                new JwtClaimValidator<List<String>>("aud", audiences -> audiences != null && audiences.contains(AUDIENCE))));
    }

    Issued issue(AccountSessions.Credentials session) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expires = now.plus(lifetime);
        if (expires.isAfter(session.expiresAt())) {
            expires = session.expiresAt();
        }
        var claims = JwtClaimsSet.builder().issuer(ISSUER).audience(List.of(AUDIENCE)).issuedAt(now)
                .expiresAt(expires).subject(session.accountId().toString())
                .claim("sid", session.sessionId().toString()).claim("preferred_username", session.username()).build();
        String value = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new Issued(value, expires);
    }

    Optional<AccountSessions.Access> authenticate(String token) {
        if (token == null) {
            return Optional.empty();
        }
        try {
            var jwt = decoder.decode(token);
            String sessionId = jwt.getClaimAsString("sid");
            String username = jwt.getClaimAsString("preferred_username");
            if (jwt.getSubject() == null || sessionId == null || username == null || username.isBlank()
                    || jwt.getExpiresAt() == null) {
                return Optional.empty();
            }
            var access = new AccountSessions.Access(UUID.fromString(sessionId), UUID.fromString(jwt.getSubject()),
                    username, jwt.getExpiresAt());
            return access.isExpired() ? Optional.empty() : Optional.of(access);
        } catch (JwtException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    record Issued(String value, Instant expiresAt) {
    }
}
