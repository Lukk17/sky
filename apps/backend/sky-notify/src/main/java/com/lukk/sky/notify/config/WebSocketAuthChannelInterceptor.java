package com.lukk.sky.notify.config;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Authenticates the STOMP CONNECT frame from one of three trusted sources, in order: a Bearer token
 * on the frame, a proxy identity the handshake verified with the shared secret, or a Bearer token
 * the ingress injected on the WebSocket upgrade.
 *
 * <p>A session user is accepted only when the handshake marked it as proxy-verified. A user
 * attribute alone is never enough, so nothing can turn a bare client header into a principal.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class WebSocketAuthChannelInterceptor implements ChannelInterceptor, Ordered {

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String CREDENTIALS_NOT_USED = "N/A";

    private final JwtDecoder jwtDecoder;
    private final JwtAuthenticationConverter jwtAuthenticationConverter = new JwtAuthenticationConverter();

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            return message;
        }
        if (StompCommand.CONNECT.equals(accessor.getCommand())) {
            authenticateConnect(accessor);
        }
        return message;
    }

    private void authenticateConnect(StompHeaderAccessor accessor) {
        String authorization = accessor.getFirstNativeHeader(AUTHORIZATION_HEADER);
        if (authorization != null && authorization.startsWith(BEARER_PREFIX)) {
            acceptBearer(accessor, authorization);
            return;
        }
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (acceptVerifiedProxyUser(accessor, sessionAttributes)) {
            return;
        }
        String handshakeAuthorization = sessionAttributes == null
                ? null
                : sessionAuthorization(sessionAttributes);
        if (handshakeAuthorization != null) {
            acceptBearer(accessor, handshakeAuthorization);
            return;
        }
        log.warn("WS CONNECT rejected: no Bearer token on the frame, no verified proxy identity, "
                + "and no Bearer token on the upgrade");
        throw new BadCredentialsException("Missing Bearer token on STOMP CONNECT");
    }

    private boolean acceptVerifiedProxyUser(StompHeaderAccessor accessor, Map<String, Object> sessionAttributes) {
        if (!isProxyVerified(sessionAttributes)) {
            return false;
        }
        Object gatewayUser = sessionAttributes.get(GatewayUserHandshakeInterceptor.GATEWAY_USER_ATTRIBUTE);
        if (!(gatewayUser instanceof String name) || name.isBlank()) {
            return false;
        }
        accessor.setUser(new UsernamePasswordAuthenticationToken(
                name, CREDENTIALS_NOT_USED, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
        log.debug("WS CONNECT accepted for verified proxy session user {}", name);
        return true;
    }

    private static boolean isProxyVerified(Map<String, Object> sessionAttributes) {
        return sessionAttributes != null
                && Boolean.TRUE.equals(
                        sessionAttributes.get(GatewayUserHandshakeInterceptor.PROXY_VERIFIED_ATTRIBUTE));
    }

    private static String sessionAuthorization(Map<String, Object> sessionAttributes) {
        Object value = sessionAttributes.get(GatewayUserHandshakeInterceptor.HANDSHAKE_AUTHORIZATION_ATTRIBUTE);
        if (value instanceof String authorization && authorization.startsWith(BEARER_PREFIX)) {
            return authorization;
        }
        return null;
    }

    private void acceptBearer(StompHeaderAccessor accessor, String authorization) {
        String token = authorization.substring(BEARER_PREFIX.length()).trim();
        try {
            Jwt jwt = jwtDecoder.decode(token);
            JwtAuthenticationToken authentication =
                    (JwtAuthenticationToken) Objects.requireNonNull(jwtAuthenticationConverter.convert(jwt));
            accessor.setUser(authentication);
            log.debug("WS CONNECT accepted for principal {}", authentication.getName());
        } catch (JwtException ex) {
            log.warn("WS CONNECT rejected: invalid JWT ({})", ex.getMessage());
            throw new BadCredentialsException("Invalid JWT on STOMP CONNECT", ex);
        }
    }
}
