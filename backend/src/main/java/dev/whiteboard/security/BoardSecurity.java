package dev.whiteboard.security;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class BoardSecurity {

    static final String ACCESS_COOKIE = "WB_ACCESS";
    static final String REFRESH_COOKIE = "WB_REFRESH";
    static final String CSRF_COOKIE = "WB_CSRF";

    @Bean
    PasswordEncoder passwordEncoder() {
        return new Argon2PasswordEncoder(16, 32, 1, 19_456, 2);
    }

    @Bean
    @ConditionalOnProperty(name = "whiteboard.auth.provision-demo", havingValue = "true")
    ApplicationRunner provisionDemoAccounts(AccountSessions accounts,
            @Value("${WHITEBOARD_MAYA_PASSWORD:}") String mayaPassword,
            @Value("${WHITEBOARD_LEE_PASSWORD:}") String leePassword) {
        return arguments -> {
            accounts.provisionDemo("maya", mayaPassword);
            accounts.provisionDemo("lee", leePassword);
        };
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @EnableWebSecurity
    static class HttpConfiguration {

        @Bean
        SecurityFilterChain boardSecurityFilterChain(HttpSecurity http, AccessTokens access,
                @Value("${whiteboard.auth.secure-cookies:true}") boolean secureCookies) {
            var csrf = new CookieCsrfTokenRepository();
            csrf.setCookieName(CSRF_COOKIE);
            csrf.setHeaderName("X-CSRF-TOKEN");
            csrf.setCookiePath("/");
            csrf.setCookieCustomizer(cookie -> cookie.httpOnly(true).secure(secureCookies).sameSite("Lax"));
            return http.authorizeHttpRequests(requests -> requests
                            .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                            .requestMatchers("/auth/me", "/boards/**").authenticated()
                            .requestMatchers("/auth/csrf", "/auth/login", "/auth/register", "/auth/refresh",
                                    "/auth/logout").permitAll()
                            .requestMatchers("/auth/**").denyAll()
                            .anyRequest().permitAll())
                    .exceptionHandling(errors -> errors.authenticationEntryPoint(
                            (request, response, failure) -> response.setStatus(HttpServletResponse.SC_UNAUTHORIZED)))
                    .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .requestCache(AbstractHttpConfigurer::disable)
                    .logout(AbstractHttpConfigurer::disable)
                    .csrf(config -> config.csrfTokenRepository(csrf))
                    .addFilterBefore(new AccessCookieFilter(access), AnonymousAuthenticationFilter.class)
                    .build();
        }
    }

    static String cookie(HttpServletRequest request, String name) {
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (name.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    private static final class AccessCookieFilter extends OncePerRequestFilter {
        private final AccessTokens access;

        private AccessCookieFilter(AccessTokens access) {
            this.access = access;
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            String path = request.getServletPath();
            return !path.startsWith("/boards/") && !path.equals("/boards")
                    && !path.equals("/auth/me") && !path.equals("/auth/logout");
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            access.authenticate(cookie(request, ACCESS_COOKIE)).ifPresent(caller -> {
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(caller, null, List.of()));
                SecurityContextHolder.setContext(context);
            });
            chain.doFilter(request, response);
        }
    }
}
