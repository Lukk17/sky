package com.lukk.sky.gateway.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Optional;

/**
 * Rewrites the identity headers on the notification upgrade.
 *
 * <p>The filter removes whatever a client sent in {@code X-Sky-User} and
 * {@code X-Sky-Notify-Proxy-Secret}, then sets both from the authenticated session and the
 * configured proxy secret. A caller cannot pass its own value to sky-notify, and a caller without
 * a session reaches notify with neither header. The notify service accepts the user only when the
 * secret matches.
 */
@Component
@Slf4j
public class GatewayUserWebFilter implements GlobalFilter, Ordered {

    public static final String GATEWAY_USER_HEADER = "X-Sky-User";
    public static final String PROXY_SECRET_HEADER = "X-Sky-Notify-Proxy-Secret";

    private final String notifyProxySecret;

    public GatewayUserWebFilter(@Value("${sky-gateway.notify-proxy-secret:}") String notifyProxySecret) {
        this.notifyProxySecret = notifyProxySecret == null ? "" : notifyProxySecret.trim();
    }

    @Override
    public int getOrder() {
        return -1000;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        if (!path.startsWith("/notifyWebsocket")) {
            return chain.filter(exchange);
        }
        ServerHttpRequest stripped = exchange.getRequest().mutate()
                .headers(headers -> headers.remove(GATEWAY_USER_HEADER))
                .headers(headers -> headers.remove(PROXY_SECRET_HEADER))
                .build();
        ServerWebExchange strippedExchange = exchange.mutate().request(stripped).build();
        return ReactiveSecurityContextHolder.getContext()
                .mapNotNull(ctx -> ctx.getAuthentication())
                .filter(Authentication::isAuthenticated)
                .filter(authentication -> !(authentication instanceof AnonymousAuthenticationToken))
                .flatMap(authentication -> Mono.justOrEmpty(principalName(authentication)))
                .doOnNext(name -> log.debug("gateway WS identity: forwarding notify upgrade as {}", name))
                .flatMap(name -> chain.filter(strippedExchange.mutate()
                        .request(withProxyIdentity(strippedExchange.getRequest(), name))
                        .build()))
                .switchIfEmpty(chain.filter(strippedExchange));
    }

    private ServerHttpRequest withProxyIdentity(ServerHttpRequest request, String name) {
        if (notifyProxySecret.isEmpty()) {
            return request;
        }
        return request.mutate()
                .headers(headers -> {
                    headers.set(GATEWAY_USER_HEADER, name);
                    headers.set(PROXY_SECRET_HEADER, notifyProxySecret);
                })
                .build();
    }

    static Optional<String> principalName(Authentication authentication) {
        return GatewayIdentity.emailOf(authentication);
    }
}
