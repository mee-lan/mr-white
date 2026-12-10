package dev.whiteboard.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableWebSecurity
class BoardSecurity {

    @Bean
    SecurityFilterChain boardSecurityFilterChain(HttpSecurity http) {
        return http.securityMatcher("/boards/{boardId}", "/boards/{boardId}/strokes", "/boards/{boardId}/clear",
                        "/boards/{boardId}/events", "/boards/{boardId}/catch-up", "/boards/{boardId}/forks",
                        "/workspace/{boardId}")
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults())
                // Each request supplies credentials. The session stores the CSRF token.
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    InMemoryUserDetailsManager boardAccounts(PasswordEncoder passwords,
            @Value("${WHITEBOARD_MAYA_PASSWORD:}") String mayaPassword,
            @Value("${WHITEBOARD_LEE_PASSWORD:}") String leePassword) {
        InMemoryUserDetailsManager accounts = new InMemoryUserDetailsManager();
        addAccount(accounts, passwords, "maya", mayaPassword);
        addAccount(accounts, passwords, "lee", leePassword);
        return accounts;
    }

    private void addAccount(InMemoryUserDetailsManager accounts, PasswordEncoder passwords,
            String username, String password) {
        if (!password.isBlank()) {
            accounts.createUser(User.withUsername(username).password(passwords.encode(password)).build());
        }
    }
}
