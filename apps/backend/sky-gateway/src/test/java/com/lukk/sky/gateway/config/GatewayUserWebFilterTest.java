package com.lukk.sky.gateway.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GatewayUserWebFilter: strip plus set identity on notify upgrade")
class GatewayUserWebFilterTest {

    private static final String PROXY_SECRET = "gateway-proxy-secret";

    private final GatewayUserWebFilter filter = new GatewayUserWebFilter(PROXY_SECRET);

    @Test
    @DisplayName("strips a spoofed user and secret then sets both from the session principal")
    void filter_whenNotifyPathWithSession_thenStripsAndSets() {
        // given
        var request = MockServerHttpRequest.get("/notifyWebsocket")
                .header(GatewayUserWebFilter.GATEWAY_USER_HEADER, "attacker@evil.test")
                .header(GatewayUserWebFilter.PROXY_SECRET_HEADER, "attacker-secret")
                .build();
        var exchange = MockServerWebExchange.from(request);
        var auth = new UsernamePasswordAuthenticationToken("user@test.com", "N/A", java.util.List.of());
        var ctx = new SecurityContextImpl(auth);
        String[] seen = new String[2];
        GatewayFilterChain chain = e -> {
            seen[0] = e.getRequest().getHeaders().getFirst(GatewayUserWebFilter.GATEWAY_USER_HEADER);
            seen[1] = e.getRequest().getHeaders().getFirst(GatewayUserWebFilter.PROXY_SECRET_HEADER);
            return Mono.empty();
        };

        // when
        filter.filter(exchange, chain)
                .contextWrite(ReactiveSecurityContextHolder.withSecurityContext(Mono.just(ctx)))
                .block();

        // then
        assertThat(seen[0]).isEqualTo("user@test.com");
        assertThat(seen[1]).isEqualTo(PROXY_SECRET);
    }

    @Test
    @DisplayName("strips both headers when the notify upgrade carries no authenticated session")
    void filter_whenNotifyPathWithoutSession_thenStripsBothHeaders() {
        // given
        var request = MockServerHttpRequest.get("/notifyWebsocket")
                .header(GatewayUserWebFilter.GATEWAY_USER_HEADER, "attacker@evil.test")
                .header(GatewayUserWebFilter.PROXY_SECRET_HEADER, "attacker-secret")
                .build();
        var exchange = MockServerWebExchange.from(request);
        String[] seen = new String[2];
        GatewayFilterChain chain = e -> {
            seen[0] = e.getRequest().getHeaders().getFirst(GatewayUserWebFilter.GATEWAY_USER_HEADER);
            seen[1] = e.getRequest().getHeaders().getFirst(GatewayUserWebFilter.PROXY_SECRET_HEADER);
            return Mono.empty();
        };

        // when
        filter.filter(exchange, chain).block();

        // then
        assertThat(seen[0]).isNull();
        assertThat(seen[1]).isNull();
    }

    @Test
    @DisplayName("strips both headers and sets neither when the context holds only an anonymous token")
    void filter_whenAnonymousAuthentication_thenSetsNeitherHeader() {
        // given
        var request = MockServerHttpRequest.get("/notifyWebsocket")
                .header(GatewayUserWebFilter.GATEWAY_USER_HEADER, "attacker@evil.test")
                .header(GatewayUserWebFilter.PROXY_SECRET_HEADER, "attacker-secret")
                .build();
        var exchange = MockServerWebExchange.from(request);
        var anonymous = new AnonymousAuthenticationToken(
                "anonymous", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));
        var ctx = new SecurityContextImpl(anonymous);
        String[] seen = new String[2];
        GatewayFilterChain chain = e -> {
            seen[0] = e.getRequest().getHeaders().getFirst(GatewayUserWebFilter.GATEWAY_USER_HEADER);
            seen[1] = e.getRequest().getHeaders().getFirst(GatewayUserWebFilter.PROXY_SECRET_HEADER);
            return Mono.empty();
        };

        // when
        filter.filter(exchange, chain)
                .contextWrite(ReactiveSecurityContextHolder.withSecurityContext(Mono.just(ctx)))
                .block();

        // then
        assertThat(seen[0]).isNull();
        assertThat(seen[1]).isNull();
    }

    @Test
    @DisplayName("sets no identity headers at all when no proxy secret is configured, so notify never sees an untrusted user")
    void filter_whenNoProxySecretConfigured_thenSetsNeitherHeader() {
        // given
        GatewayUserWebFilter unconfigured = new GatewayUserWebFilter("");
        var request = MockServerHttpRequest.get("/notifyWebsocket")
                .header(GatewayUserWebFilter.GATEWAY_USER_HEADER, "attacker@evil.test")
                .header(GatewayUserWebFilter.PROXY_SECRET_HEADER, "attacker-secret")
                .build();
        var exchange = MockServerWebExchange.from(request);
        var auth = new UsernamePasswordAuthenticationToken("user@test.com", "N/A", java.util.List.of());
        var ctx = new SecurityContextImpl(auth);
        String[] seen = new String[2];
        GatewayFilterChain chain = e -> {
            seen[0] = e.getRequest().getHeaders().getFirst(GatewayUserWebFilter.GATEWAY_USER_HEADER);
            seen[1] = e.getRequest().getHeaders().getFirst(GatewayUserWebFilter.PROXY_SECRET_HEADER);
            return Mono.empty();
        };

        // when
        unconfigured.filter(exchange, chain)
                .contextWrite(ReactiveSecurityContextHolder.withSecurityContext(Mono.just(ctx)))
                .block();

        // then
        assertThat(seen[0]).isNull();
        assertThat(seen[1]).isNull();
    }

    @Test
    @DisplayName("leaves non-notify paths untouched including client header")
    void filter_whenOtherPath_thenUntouched() {
        // given
        var request = MockServerHttpRequest.get("/api/v1/offers")
                .header(GatewayUserWebFilter.GATEWAY_USER_HEADER, "attacker@evil.test")
                .build();
        var exchange = MockServerWebExchange.from(request);
        String[] seen = new String[1];
        GatewayFilterChain chain = e -> {
            seen[0] = e.getRequest().getHeaders().getFirst(GatewayUserWebFilter.GATEWAY_USER_HEADER);
            return Mono.empty();
        };

        // when
        filter.filter(exchange, chain).block();

        // then
        assertThat(seen[0]).isEqualTo("attacker@evil.test");
    }
}
