package dev.whiteboard.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountSessions {

    private static final Duration SESSION_LIFETIME = Duration.ofDays(7);
    private static final Pattern USERNAME = Pattern.compile("[a-z][a-z0-9_-]{2,31}");
    private static final Pattern REFRESH = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Set<String> COMMON_PASSWORDS = Set.of(
            "passwordpassword", "password123456789", "123456789012345", "1234567890123456",
            "12345678901234567890", "qwertyuiopasdfgh", "qwertyuiopasdfghjkl",
            "letmeinletmeinletmein", "iloveyouiloveyou", "correcthorsebatterystaple",
            "changemechangeme", "adminadminadmin");
    private final SecureRandom random = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final String dummyHash;

    AccountSessions(JdbcTemplate jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    boolean register(String username, String password) {
        if (!acceptable(username, password)) {
            throw new IllegalArgumentException("Choose a valid username and a password of 15 to 128 characters");
        }
        return jdbc.update("""
                INSERT INTO whiteboard.accounts (username, password_hash)
                SELECT ?, ? WHERE NOT EXISTS (SELECT 1 FROM whiteboard.accounts WHERE lower(username) = ?)
                ON CONFLICT (username) DO NOTHING
                """, username, passwords.encode(password), username) == 1;
    }

    void provisionDemo(String username, String password) {
        if (password.isBlank()) {
            return;
        }
        if (!acceptable(username, password)) {
            throw new IllegalStateException("Configured demo password does not meet the account password policy");
        }
        jdbc.update("""
                UPDATE whiteboard.accounts SET password_hash = ?
                WHERE username = ? AND password_hash IS NULL
                """, passwords.encode(password), username);
    }

    private boolean acceptable(String username, String password) {
        if (username == null || !USERNAME.matcher(username).matches() || password == null || password.length() > 256) {
            return false;
        }
        int size = password.codePointCount(0, password.length());
        String lower = password.toLowerCase(Locale.ROOT);
        return size >= 15 && size <= 128 && !COMMON_PASSWORDS.contains(lower)
                && !lower.matches(Pattern.quote(username) + "(?:[0-9!?._-]*)");
    }

    @Transactional
    public Optional<Credentials> login(String username, String password) {
        if (username == null || username.length() > 128 || password == null || password.length() > 256) {
            return Optional.empty();
        }
        var account = jdbc.query("""
                SELECT id, username, password_hash FROM whiteboard.accounts
                WHERE username = ? AND password_hash IS NOT NULL
                """, (row, index) -> new Account(row.getObject("id", UUID.class),
                row.getString("username"), row.getString("password_hash")), username).stream().findFirst();
        boolean matched = passwords.matches(password, account.map(Account::passwordHash).orElse(dummyHash));
        if (account.isEmpty() || !matched) {
            return Optional.empty();
        }
        Account owner = account.orElseThrow();
        UUID sessionId = UUID.randomUUID();
        Instant expiresAt = Instant.now().plus(SESSION_LIFETIME);
        jdbc.update("INSERT INTO whiteboard.account_sessions (id, account_id, expires_at) VALUES (?, ?, ?)",
                sessionId, owner.id(), atUtc(expiresAt));
        return Optional.of(issueRefresh(sessionId, owner.id(), expiresAt));
    }

    @Transactional
    public Optional<Credentials> rotate(String token) {
        if (!validRefresh(token)) {
            return Optional.empty();
        }
        byte[] hash = digest(token);
        var session = jdbc.query("""
                SELECT session.id, session.account_id, session.expires_at, session.revoked_at
                FROM whiteboard.refresh_tokens token
                JOIN whiteboard.account_sessions session ON session.id = token.session_id
                WHERE token.digest = ? FOR UPDATE OF session
                """, (row, index) -> new Session(row.getObject("id", UUID.class),
                row.getObject("account_id", UUID.class), row.getObject("expires_at", OffsetDateTime.class).toInstant(),
                row.getObject("revoked_at", OffsetDateTime.class) != null), hash).stream().findFirst();
        if (session.isEmpty() || session.get().revoked() || !Instant.now().isBefore(session.get().expiresAt())) {
            return Optional.empty();
        }

        Session current = session.orElseThrow();
        int consumed = jdbc.update("""
                UPDATE whiteboard.refresh_tokens SET used_at = now()
                WHERE digest = ? AND used_at IS NULL
                """, hash);
        if (consumed == 0) {
            revoke(current.id());
            // Return normally so the revocation commits before the controller returns 401.
            return Optional.empty();
        }
        return Optional.of(issueRefresh(current.id(), current.accountId(), current.expiresAt()));
    }

    @Transactional
    public void logout(String refresh, Access access) {
        if (access != null) {
            revoke(access.sessionId());
        } else if (validRefresh(refresh)) {
            jdbc.update("""
                    UPDATE whiteboard.account_sessions SET revoked_at = now()
                    WHERE id = (SELECT session_id FROM whiteboard.refresh_tokens WHERE digest = ?)
                        AND revoked_at IS NULL
                    """, digest(refresh));
        }
    }

    private void revoke(UUID session) {
        jdbc.update("UPDATE whiteboard.account_sessions SET revoked_at = now() WHERE id = ? AND revoked_at IS NULL", session);
    }

    Optional<Access> activeAccess(UUID sessionId, UUID accountId, Instant expiresAt) {
        if (!Instant.now().isBefore(expiresAt)) {
            return Optional.empty();
        }
        return jdbc.query("""
                SELECT account.username FROM whiteboard.account_sessions session
                JOIN whiteboard.accounts account ON account.id = session.account_id
                WHERE session.id = ? AND account.id = ? AND session.revoked_at IS NULL
                    AND session.expires_at > now() AND account.password_hash IS NOT NULL
                """, (row, index) -> new Access(sessionId, accountId, row.getString("username"), expiresAt),
                sessionId, accountId).stream().findFirst();
    }

    public boolean active(Access access) {
        return activeAccess(access.sessionId(), access.accountId(), access.expiresAt()).isPresent();
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
    void removeExpiredSessions() {
        jdbc.update("DELETE FROM whiteboard.account_sessions WHERE expires_at <= now()");
    }

    private Credentials issueRefresh(UUID sessionId, UUID accountId, Instant expiresAt) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("INSERT INTO whiteboard.refresh_tokens (digest, session_id) VALUES (?, ?)", digest(token), sessionId);
        return new Credentials(sessionId, accountId, token, expiresAt);
    }

    private static boolean validRefresh(String token) {
        return token != null && REFRESH.matcher(token).matches();
    }

    private static byte[] digest(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private static OffsetDateTime atUtc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private record Account(UUID id, String username, String passwordHash) {
    }

    private record Session(UUID id, UUID accountId, Instant expiresAt, boolean revoked) {
    }

    record Credentials(UUID sessionId, UUID accountId, String refreshToken, Instant expiresAt) {
    }

    public record Access(UUID sessionId, UUID accountId, String username, Instant expiresAt) implements Principal {
        @Override
        public String getName() {
            return username;
        }
    }
}
