# sky-gateway

Local-development edge proxy for the Sky platform, built on Spring Cloud Gateway.

No Helm chart deploys it and no cluster runs it. In a cluster the same job is done by nginx-ingress rewrite annotations plus oauth2-proxy. This module gives you the same URL surface on `http://localhost:5777` so you never have to remember which service owns which port.

The release pipeline does still build and push `lukk17/sky-gateway:v<version>` with the four service images, so a Compose stack on another host can pull the gateway instead of building it. The chart-pinning step skips it, because there is no chart to pin.

The Spring Cloud release train is pinned in [gradle/libs.versions.toml](../../../gradle/libs.versions.toml), which is where to bump it.

---

### Routes

| Published path | Upstream variable | Default upstream |
|---|---|---|
| `/api/v1/offers`, `/api/v1/search`, `/api/v1/owner/offers` | `OFFER_URI` | `http://localhost:5552` |
| `/api/v1/bookings`, `/api/v1/user/bookings` | `BOOKING_URI` | `http://localhost:5555` |
| `/api/v1/messages` | `MESSAGE_URI` | `http://localhost:5553` |
| `/notifyWebsocket` | `NOTIFY_URI` | `http://localhost:5554` |
| `/offer/swagger-ui.html`, `/offer/swagger-ui`, `/offer/v3/api-docs` | `OFFER_URI` | `http://localhost:5552` |
| `/booking/swagger-ui.html`, `/booking/swagger-ui`, `/booking/v3/api-docs` | `BOOKING_URI` | `http://localhost:5555` |
| `/msg/swagger-ui.html`, `/msg/swagger-ui`, `/msg/v3/api-docs` | `MESSAGE_URI` | `http://localhost:5553` |

No API path is rewritten. The published path is the path the service serves, so the gateway only decides which service a resource belongs to and then forwards the request unchanged. That works because the three REST services own disjoint top-level resources, so a new one has to stay disjoint from the other two and has to be added here and to that service ingress, or it is unreachable from outside.

The six documentation paths are the exception, and they are the exception because they are the one thing the three services do not own disjointly: every one of them serves the same `/swagger-ui` and `/v3/api-docs`, so a service prefix is the only way to say which document you want. The prefix is stripped before the request goes upstream and handed back as `X-Forwarded-Prefix`, so the Swagger UI page asks for its own assets and its own document under the same prefix it was served from. Open one at `http://localhost:5777/offer/swagger-ui.html`, which redirects to the page under the same prefix, and swap `offer` for `booking` or `msg` for the other two. These six mirror the swagger ingresses in the three Helm charts exactly, so the same URL works against the cluster with only the host changed.

The routes are declared in [src/main/resources/application.yaml](src/main/resources/application.yaml). The three API routes mirror the production nginx ingress paths exactly, so a request that works here works against the cluster with only the host changed. The fourth mirrors the `sky-notify` Ingress, which also serves `/notifyWebsocket` unchanged, see below.

The notification route predicate is `/notifyWebsocket/**` because that is the exact path `sky-notify` registers its STOMP endpoint on, so a WebSocket client connects through the gateway at `ws://localhost:5777/notifyWebsocket`. Two tests in [src/test/java/com/lukk/sky/gateway/config/SecurityConfigLocalProfileTest.java](src/test/java/com/lukk/sky/gateway/config/SecurityConfigLocalProfileTest.java) pin it: one asserts `/notifyWebsocket/info` reaches the route, the other asserts the old `/notify/**` prefix now matches nothing and returns 404.

`GatewayUserWebFilter` makes the gateway the trusted proxy on that route. It strips any client-supplied `X-Sky-User` and `X-Sky-Notify-Proxy-Secret`, then sets both from the authenticated session and `SKY_NOTIFY_PROXY_SECRET`. With no configured secret it sets neither, because a user header notify would reject is worse than no identity. sky-notify accepts the user only when that secret matches, and rejects a bare user header outright, so the published notify port is no longer a way to claim another user's identity. The filter has its own test class, [src/test/java/com/lukk/sky/gateway/config/GatewayUserWebFilterTest.java](src/test/java/com/lukk/sky/gateway/config/GatewayUserWebFilterTest.java), which pins the overwrite, the no-session strip, and the no-secret case.

The cluster matches. `sky-notify` ships an Ingress in its Helm chart on the same `/notifyWebsocket` prefix with no rewrite, gated by the oauth2-proxy `auth-url` and `auth-response-headers` annotations; the injected `Authorization` header is what the handshake validates. This gateway route is the Compose and bare-Gradle equivalent of it rather than a local-only workaround.

Inside Docker Compose the upstream URIs are overridden to Docker service names, so the gateway resolves each service on the `sky-network` bridge:

```text
BOOKING_URI=http://sky-booking:5555
OFFER_URI=http://sky-offer:5552
MESSAGE_URI=http://sky-message:5553
NOTIFY_URI=http://sky-notify:5554
```

---

### Running it

No authentication, under the `local` profile. The gateway forwards everything and validates nothing, which is what you want while working on one service. The profile is not optional here: leave it off and the OIDC chain activates instead, and startup fails on the unresolved `KEYCLOAK_ISSUER_URI` placeholder. Never run the `local` profile on a shared network: it permits every exchange with no authentication and is loopback-only development.

The session responder returns the session token inside JSON; callers must keep a strict Content-Security-Policy with no `unsafe-inline` and no `unsafe-eval` so an injected script cannot read it.

Unix shell:

```bash
./apps/backend/gradlew -p apps/backend :sky-gateway:bootRun --args='--spring.profiles.active=local'
```

PowerShell:

```powershell
.\apps/backend\gradlew.bat :sky-gateway:bootRun --args='--spring.profiles.active=local'
```

The `default` and `prod` profiles turn on the Keycloak OIDC login flow and the `TokenRelay` filter, so the gateway obtains the token and forwards it downstream. No profile at all also does, because the implicit `default` profile is then active. This chain needs `KEYCLOAK_ISSUER_URI`, `KEYCLOAK_CLIENT_ID`, and `KEYCLOAK_CLIENT_SECRET`. The `local` profile is the permit-all chain and needs none of them.

Unix shell:

```bash
./apps/backend/gradlew -p apps/backend :sky-gateway:bootRun
```

PowerShell:

```powershell
.\apps/backend\gradlew.bat :sky-gateway:bootRun
```

With the whole stack in Docker Compose:

```bash
docker compose -f config/docker/docker-compose.yaml up --build -d
```

[config/docker/docker-compose.yaml](../../../config/docker/docker-compose.yaml) sets `SPRING_PROFILES_ACTIVE=default` on this service, so the compose gateway runs the OIDC chain and reads the Keycloak variables that file supplies. To run the permit-all `local` chain instead, override that variable with `local`. The gateway listens on 5777, and the individual service ports stay published for direct calls.

---

### Building the image

The Dockerfile copies the root build files, `buildSrc`, `sky-common`, and this module, so the build context is the backend root (`apps/backend`) and not the module directory. Every sky image carries two tags, the version and `latest`, so apply both from the one build. A local tag carries no leading `v`, a published `lukk17/sky-gateway` tag does. [config/docker/docker-compose.yaml](../../../config/docker/docker-compose.yaml) does the same thing for you.

```bash
docker build . -f sky-gateway/docker/Dockerfile -t sky-gateway:2.0.0 -t sky-gateway:latest
```

---

### Configuration

Everything tuneable is in [src/main/resources/application.yaml](src/main/resources/application.yaml). The OIDC client registration and the token-relay copies of the four routes live in a second document below the `---` separator at the bottom of that file, selected by `spring.config.activate.on-profile: "default,prod"`, so they apply under `default` and `prod`. The `local` profile is the permit-all chain and uses neither the OIDC registration nor the token-relay routes.

| Variable | Default | Purpose |
|---|---|---|
| `GATEWAY_PORT` | `5777` | Port the gateway listens on |
| `OFFER_URI` | `http://localhost:5552` | sky-offer upstream |
| `BOOKING_URI` | `http://localhost:5555` | sky-booking upstream |
| `MESSAGE_URI` | `http://localhost:5553` | sky-message upstream |
| `NOTIFY_URI` | `http://localhost:5554` | sky-notify upstream |
| `GATEWAY_DEBUG` | `INFO` | Log level for the gateway's own routing logs |
| `KEYCLOAK_ISSUER_URI` | none | Required under `default` and `prod` |
| `KEYCLOAK_CLIENT_ID` | none | Required under `default` and `prod` |
| `KEYCLOAK_CLIENT_SECRET` | none | Required under `default` and `prod` |

---

### Why this module exists

The production edge is nginx-ingress path routing plus oauth2-proxy, and neither is practical to run on a laptop without a Kubernetes cluster. This module reproduces the URL surface, the `/api/v1/...` paths the services serve, without one, so the Bruno collection and the frontend work against `http://localhost:5777` whether the backend is running from Gradle, from Docker Compose, or in a local cluster.

---

### Docs map

| Document | What it covers |
|---|---|
| [../../../README.md](../../../README.md) | Platform overview, modules, build, ports |
| [AGENTS.md](AGENTS.md) | Module-local agent and coding conventions |
| [../../../config/local-dev/local_README.md](../../../config/local-dev/local_README.md) | Running the platform locally, with and without Compose |
| [../../../docs/api/README.md](../../../docs/api/README.md) | Bruno collection, which targets this gateway by default |
