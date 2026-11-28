package com.lukk.sky.notify.config;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Reads the identity a trusted proxy asserts on the WebSocket upgrade.
 *
 * <p>{@code X-Sky-User} is accepted only when the request also carries the shared
 * {@code X-Sky-Notify-Proxy-Secret}, compared in constant time. A request that presents a user
 * without the secret is rejected outright, so the notify port can never be reached directly with a
 * forged identity. When no secret is configured the user header is never trusted.
 *
 * <p>A Bearer token on the upgrade, which is how the Kubernetes ingress hands over the
 * oauth2-proxy session, is copied into the session for the CONNECT interceptor to validate.
 */
@Component
@Slf4j
public class GatewayUserHandshakeInterceptor implements HandshakeInterceptor {

    public static final String GATEWAY_USER_HEADER = "X-Sky-User";
    public static final String PROXY_SECRET_HEADER = "X-Sky-Notify-Proxy-Secret";
    public static final String GATEWAY_USER_ATTRIBUTE = "skyGatewayUser";
    public static final String PROXY_VERIFIED_ATTRIBUTE = "skyProxyVerified";
    public static final String HANDSHAKE_AUTHORIZATION_ATTRIBUTE = "skyHandshakeAuthorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private final String proxySecret;

    public GatewayUserHandshakeInterceptor(@Value("${sky.notify.proxy-secret:}") String proxySecret) {
        this.proxySecret = proxySecret == null ? "" : proxySecret.trim();
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes) {
        String name = firstNonBlank(request.getHeaders().get(GATEWAY_USER_HEADER));
        if (name != null) {
            if (!isTrustedProxy(request)) {
                log.warn("WS handshake rejected: {} supplied without a valid {}", GATEWAY_USER_HEADER,
                        PROXY_SECRET_HEADER);
                return false;
            }
            attributes.put(GATEWAY_USER_ATTRIBUTE, name);
            attributes.put(PROXY_VERIFIED_ATTRIBUTE, Boolean.TRUE);
        }
        String authorization = firstNonBlank(request.getHeaders().get(HttpHeaders.AUTHORIZATION));
        if (authorization != null && authorization.startsWith(BEARER_PREFIX)) {
            attributes.put(HANDSHAKE_AUTHORIZATION_ATTRIBUTE, authorization);
        }
        return true;
    }

    private boolean isTrustedProxy(ServerHttpRequest request) {
        if (proxySecret.isEmpty()) {
            return false;
        }
        String presented = firstNonBlank(request.getHeaders().get(PROXY_SECRET_HEADER));
        if (presented == null) {
            return false;
        }
        return MessageDigest.isEqual(
                proxySecret.getBytes(StandardCharsets.UTF_8),
                presented.getBytes(StandardCharsets.UTF_8));
    }

    private static String firstNonBlank(List<String> values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Exception exception) {
    }
}
