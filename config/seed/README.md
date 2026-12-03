# config/seed

Local demo dataset: 4 users, 12 offers, 21 bookings, 24 messages, and two photos per offer (an exterior cover and an interior gallery shot).

All seed users share password `local`.

The seed also owns the local Keycloak setup that the production realm file deliberately omits:

- it creates the four users and sets their passwords and realm roles,
- it sets the `sky-backend` client secret from `KEYCLOAK_CLIENT_SECRET`,
- it enables direct access grants on that client so the Bruno password grant works.

The Compose stack imports [config/k8s/helm/infra/keycloak/files/sky-realm-local.json](../k8s/helm/infra/keycloak/files/sky-realm-local.json), which already carries the same four users and the demo client secret, so the stack works before the seed runs. The seed keeps that state converged and is safe to rerun.

## Local-only guard

The seed refuses to run against a non-local Keycloak. Before any network call it parses `KEYCLOAK_BASE` and allows only these hosts:

- `localhost`
- `127.0.0.1`
- `::1`
- `keycloak`
- `host.docker.internal`
- a host ending in `.localhost`
- a host ending in `.nip.io`
- `keycloak.test`

Any other host is refused with a message naming the host, before the seed creates a user or changes a client. The default `http://localhost:5777/auth`, the Compose `http://keycloak:8080/auth` and the k3d `http://keycloak.127.0.0.1.nip.io:5777` all pass.

`SEED_ALLOW_REMOTE=true` skips the guard. Use it only for a deliberate non-local test instance you own. Do not use it against production: the seed sets known demo passwords and enables direct access grants.

Run (compose or k3d must be running first):

```powershell
$env:TLS_INSECURE = "1"; node config/seed/seed.mjs
```

```bash
TLS_INSECURE=1 node config/seed/seed.mjs
```

Environment:

| Variable | Default | Purpose |
|---|---|---|
| `KEYCLOAK_BASE` | `http://localhost:5777/auth` | Keycloak base URL through the edge |
| `EDGE_BASE` | `http://localhost:5777` | Sky edge URL |
| `KEYCLOAK_ADMIN_USER` | `admin` | Keycloak administrator |
| `KEYCLOAK_ADMIN_PASSWORD` | `admin` | Keycloak administrator password |
| `KEYCLOAK_CLIENT_ID` | `sky-backend` | Client that receives the local secret and direct access grants |
| `KEYCLOAK_CLIENT_SECRET` | `dev-only-change-in-prod` | Local client secret, shared with oauth2-proxy and the Bruno environment |
| `SEED_ALLOW_REMOTE` | unset | Set to exactly `true` to skip the local-only host guard. Never use against production |
| `TLS_INSECURE` | unset | Set to `1` to skip TLS verification against a self-signed Keycloak certificate |
