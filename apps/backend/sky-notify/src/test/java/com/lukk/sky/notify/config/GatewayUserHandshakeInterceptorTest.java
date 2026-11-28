package com.lukk.sky.notify.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("GatewayUserHandshakeInterceptor: trusted proxy identity extraction")
class GatewayUserHandshakeInterceptorTest {

    private static final String PROXY_SECRET = "test-proxy-secret";

    private final GatewayUserHandshakeInterceptor interceptor =
            new GatewayUserHandshakeInterceptor(PROXY_SECRET);
    private final WebSocketHandler handler = mock(WebSocketHandler.class);
    private final ServerHttpResponse response = mock(ServerHttpResponse.class);

    @Test
    @DisplayName("accepts X-Sky-User only when the trusted proxy secret matches")
    void beforeHandshake_whenSecretMatches_thenUsesProxyIdentity() {
        // given
        Map<String, Object> attributes = new HashMap<>();

        // when
        boolean result = interceptor.beforeHandshake(
                request(Map.of(
                        GatewayUserHandshakeInterceptor.GATEWAY_USER_HEADER, List.of("gateway@test.com"),
                        GatewayUserHandshakeInterceptor.PROXY_SECRET_HEADER, List.of(PROXY_SECRET))),
                response, handler, attributes);

        // then
        assertThat(result).isTrue();
        assertThat(attributes).containsEntry(
                GatewayUserHandshakeInterceptor.GATEWAY_USER_ATTRIBUTE, "gateway@test.com");
        assertThat(attributes).containsEntry(
                GatewayUserHandshakeInterceptor.PROXY_VERIFIED_ATTRIBUTE, Boolean.TRUE);
    }

    @Test
    @DisplayName("rejects a spoofed X-Sky-User that arrives without the proxy secret")
    void beforeHandshake_whenUserHeaderHasNoSecret_thenRejectsHandshake() {
        // given
        Map<String, Object> attributes = new HashMap<>();

        // when
        boolean result = interceptor.beforeHandshake(
                request(Map.of(GatewayUserHandshakeInterceptor.GATEWAY_USER_HEADER, List.of("victim@test.com"))),
                response, handler, attributes);

        // then
        assertThat(result).isFalse();
        assertThat(attributes).doesNotContainKey(GatewayUserHandshakeInterceptor.GATEWAY_USER_ATTRIBUTE);
        assertThat(attributes).doesNotContainKey(GatewayUserHandshakeInterceptor.PROXY_VERIFIED_ATTRIBUTE);
    }

    @Test
    @DisplayName("rejects a spoofed X-Sky-User that arrives with the wrong proxy secret")
    void beforeHandshake_whenSecretDoesNotMatch_thenRejectsHandshake() {
        // given
        Map<String, Object> attributes = new HashMap<>();

        // when
        boolean result = interceptor.beforeHandshake(
                request(Map.of(
                        GatewayUserHandshakeInterceptor.GATEWAY_USER_HEADER, List.of("victim@test.com"),
                        GatewayUserHandshakeInterceptor.PROXY_SECRET_HEADER, List.of("wrong-secret"))),
                response, handler, attributes);

        // then
        assertThat(result).isFalse();
        assertThat(attributes).doesNotContainKey(GatewayUserHandshakeInterceptor.GATEWAY_USER_ATTRIBUTE);
    }

    @Test
    @DisplayName("rejects a spoofed user header when the service holds no configured secret")
    void beforeHandshake_whenNoSecretIsConfigured_thenRejectsUserHeader() {
        // given
        GatewayUserHandshakeInterceptor unconfigured = new GatewayUserHandshakeInterceptor("");
        Map<String, Object> attributes = new HashMap<>();

        // when
        boolean result = unconfigured.beforeHandshake(
                request(Map.of(
                        GatewayUserHandshakeInterceptor.GATEWAY_USER_HEADER, List.of("victim@test.com"),
                        GatewayUserHandshakeInterceptor.PROXY_SECRET_HEADER, List.of(""))),
                response, handler, attributes);

        // then
        assertThat(result).isFalse();
        assertThat(attributes).doesNotContainKey(GatewayUserHandshakeInterceptor.GATEWAY_USER_ATTRIBUTE);
    }

    @Test
    @DisplayName("sets no proxy identity when X-Auth-Request-Email arrives on its own")
    void beforeHandshake_whenOnlyEdgeEmailPresent_thenSetsNothing() {
        // given
        Map<String, Object> attributes = new HashMap<>();

        // when
        boolean result = interceptor.beforeHandshake(
                request(Map.of("X-Auth-Request-Email", List.of("spoofed@evil.test"))),
                response, handler, attributes);

        // then
        assertThat(result).isTrue();
        assertThat(attributes).doesNotContainKey(GatewayUserHandshakeInterceptor.GATEWAY_USER_ATTRIBUTE);
    }

    @Test
    @DisplayName("sets no identity when no identity header is present")
    void beforeHandshake_whenNoIdentityHeaders_thenSetsNothing() {
        // given
        Map<String, Object> attributes = new HashMap<>();

        // when
        boolean result = interceptor.beforeHandshake(request(Map.of()), response, handler, attributes);

        // then
        assertThat(result).isTrue();
        assertThat(attributes).doesNotContainKey(GatewayUserHandshakeInterceptor.GATEWAY_USER_ATTRIBUTE);
    }

    @Test
    @DisplayName("ignores a blank proxy user even when the secret matches")
    void beforeHandshake_whenProxyUserBlank_thenSetsNothing() {
        // given
        Map<String, Object> attributes = new HashMap<>();

        // when
        boolean result = interceptor.beforeHandshake(
                request(Map.of(
                        GatewayUserHandshakeInterceptor.GATEWAY_USER_HEADER, List.of("  "),
                        GatewayUserHandshakeInterceptor.PROXY_SECRET_HEADER, List.of(PROXY_SECRET))),
                response, handler, attributes);

        // then
        assertThat(result).isTrue();
        assertThat(attributes).doesNotContainKey(GatewayUserHandshakeInterceptor.GATEWAY_USER_ATTRIBUTE);
    }

    @Test
    @DisplayName("captures an Authorization header injected by the ingress for the CONNECT frame to validate")
    void beforeHandshake_whenBearerHeaderPresent_thenStoresItForConnect() {
        // given
        Map<String, Object> attributes = new HashMap<>();

        // when
        boolean result = interceptor.beforeHandshake(
                request(Map.of(HttpHeaders.AUTHORIZATION, List.of("Bearer ingress-token"))),
                response, handler, attributes);

        // then
        assertThat(result).isTrue();
        assertThat(attributes).containsEntry(
                GatewayUserHandshakeInterceptor.HANDSHAKE_AUTHORIZATION_ATTRIBUTE, "Bearer ingress-token");
    }

    private static ServerHttpRequest request(Map<String, List<String>> headers) {
        ServerHttpRequest serverHttpRequest = mock(ServerHttpRequest.class);
        HttpHeaders httpHeaders = new HttpHeaders();
        headers.forEach(httpHeaders::put);
        when(serverHttpRequest.getHeaders()).thenReturn(httpHeaders);
        return serverHttpRequest;
    }
}
