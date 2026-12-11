package dev.whiteboard.security;

import java.time.Duration;
import java.time.Instant;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/auth")
class AccountsController {

    private final AccountSessions sessions;
    private final AccessTokens access;
    private final boolean secure;

    AccountsController(AccountSessions sessions, AccessTokens access,
            @Value("${whiteboard.auth.secure-cookies:true}") boolean secure) {
        this.sessions = sessions;
        this.access = access;
        this.secure = secure;
    }

    @GetMapping("/csrf")
    @SecurityRequirements
    @Operation(summary = "Obtain the header and cookie for a CSRF-protected request", responses = @ApiResponse(responseCode = "204"))
    ResponseEntity<Void> csrf(@Parameter(hidden = true) CsrfToken token) {
        return ResponseEntity.noContent().header(token.getHeaderName(), token.getToken()).build();
    }

    @PostMapping("/register")
    @SecurityRequirements
    @Operation(summary = "Register a new account", responses = {
            @ApiResponse(responseCode = "201"), @ApiResponse(responseCode = "400"),
            @ApiResponse(responseCode = "403"), @ApiResponse(responseCode = "409")})
    ResponseEntity<Void> register(@RequestBody Login request) {
        try {
            if (!sessions.register(request.username(), request.password())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Username unavailable");
            }
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        }
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @PostMapping("/login")
    @SecurityRequirements
    @Operation(summary = "Set access and refresh cookies using account credentials", responses = {
            @ApiResponse(responseCode = "204"), @ApiResponse(responseCode = "401"), @ApiResponse(responseCode = "403")})
    ResponseEntity<Void> login(@RequestBody Login request) {
        return sessions.login(request.username(), request.password()).map(this::authenticated)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    @PostMapping("/refresh")
    @SecurityRequirements
    @Operation(summary = "Rotate the refresh cookie and issue a new access JWT", responses = {
            @ApiResponse(responseCode = "204"), @ApiResponse(responseCode = "401"), @ApiResponse(responseCode = "403")})
    ResponseEntity<Void> refresh(HttpServletRequest request) {
        return sessions.rotate(BoardSecurity.cookie(request, BoardSecurity.REFRESH_COOKIE)).map(this::authenticated)
                .orElseGet(() -> cleared(ResponseEntity.status(HttpStatus.UNAUTHORIZED)));
    }

    @PostMapping("/logout")
    @SecurityRequirements
    @Operation(summary = "Revoke refresh and expire the browser's authentication cookies",
            description = "A previously issued access JWT remains valid until it expires.", responses = {
            @ApiResponse(responseCode = "204"), @ApiResponse(responseCode = "403")})
    ResponseEntity<Void> logout(HttpServletRequest request, @AuthenticationPrincipal AccountSessions.Access caller) {
        sessions.logout(BoardSecurity.cookie(request, BoardSecurity.REFRESH_COOKIE), caller);
        return cleared(ResponseEntity.noContent());
    }

    @GetMapping("/me")
    @Operation(summary = "Read the current account", responses = {
            @ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "401")})
    CurrentAccount me(@AuthenticationPrincipal AccountSessions.Access caller) {
        return new CurrentAccount(caller.username());
    }

    private ResponseEntity<Void> authenticated(AccountSessions.Credentials credentials) {
        AccessTokens.Issued token = access.issue(credentials);
        Instant now = Instant.now();
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE,
                cookie(BoardSecurity.ACCESS_COOKIE, token.value(), "/", Duration.between(now, token.expiresAt())),
                cookie(BoardSecurity.REFRESH_COOKIE, credentials.refreshToken(), "/auth",
                        Duration.between(now, credentials.expiresAt()))).build();
    }

    private ResponseEntity<Void> cleared(ResponseEntity.HeadersBuilder<?> response) {
        return response.header(HttpHeaders.SET_COOKIE,
                cookie(BoardSecurity.ACCESS_COOKIE, "", "/", Duration.ZERO),
                cookie(BoardSecurity.REFRESH_COOKIE, "", "/auth", Duration.ZERO)).build();
    }

    private String cookie(String name, String value, String path, Duration lifetime) {
        return ResponseCookie.from(name, value).path(path).httpOnly(true).secure(secure).sameSite("Lax")
                .maxAge(lifetime.isNegative() ? Duration.ZERO : lifetime).build().toString();
    }

    record Login(String username, String password) {
        @Override
        public String toString() {
            return "Login[credentials redacted]";
        }
    }

    record CurrentAccount(String username) {
    }
}
