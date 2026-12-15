package dev.whiteboard.presence;

import java.util.Map;
import java.util.UUID;

import dev.whiteboard.board.BoardMemberships;
import dev.whiteboard.security.AccountSessions.Access;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.WebUtils;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Profile("redis")
@EnableWebSocket
class PresenceWebSocketConfiguration implements WebSocketConfigurer {

    static final String BINDING_ATTRIBUTE = PresenceWebSocketConfiguration.class.getName() + ".binding";

    private final BoardMemberships memberships;
    private final PresenceWebSocket presence;

    PresenceWebSocketConfiguration(BoardMemberships memberships, PresenceWebSocket presence) {
        this.memberships = memberships;
        this.presence = presence;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(presence, "/boards/{boardId}/presence").addInterceptors(new PresenceHandshake());
    }

    record Binding(UUID boardId, Access caller) {
        RedisPresenceLeases.Identity owner() {
            return new RedisPresenceLeases.Identity(caller.accountId(), caller.sessionId());
        }
    }

    private final class PresenceHandshake implements HandshakeInterceptor {

        @Override
        public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                WebSocketHandler handler, Map<String, Object> attributes) {
            if (!sameOrigin(request)) {
                return reject(response, HttpStatus.FORBIDDEN);
            }
            if (!(request.getPrincipal() instanceof Authentication authentication)
                    || !(authentication.getPrincipal() instanceof Access caller) || caller.isExpired()) {
                return reject(response, HttpStatus.UNAUTHORIZED);
            }

            var servletRequest = ((ServletServerHttpRequest) request).getServletRequest();
            if (!(servletRequest.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> path)
                    || !(path.get("boardId") instanceof String requestedBoard)) {
                return reject(response, HttpStatus.BAD_REQUEST);
            }
            UUID boardId;
            try {
                boardId = UUID.fromString(requestedBoard);
            } catch (IllegalArgumentException exception) {
                return reject(response, HttpStatus.BAD_REQUEST);
            }

            try {
                var membership = memberships.findMembership(boardId, caller.accountId());
                if (membership.isEmpty()) {
                    return reject(response, HttpStatus.NOT_FOUND);
                }
                if (!membership.orElseThrow()) {
                    return reject(response, HttpStatus.FORBIDDEN);
                }
            } catch (DataAccessException exception) {
                return reject(response, HttpStatus.SERVICE_UNAVAILABLE);
            }
            attributes.put(BINDING_ATTRIBUTE, new Binding(boardId, caller));
            return true;
        }

        private boolean sameOrigin(ServerHttpRequest request) {
            try {
                return request.getHeaders().getOrigin() != null && WebUtils.isSameOrigin(request);
            } catch (IllegalArgumentException exception) {
                return false;
            }
        }

        private boolean reject(ServerHttpResponse response, HttpStatus status) {
            response.setStatusCode(status);
            return false;
        }

        @Override
        public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                WebSocketHandler handler, Exception exception) {
        }
    }
}
