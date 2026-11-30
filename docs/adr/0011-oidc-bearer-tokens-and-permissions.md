# ADR-0011: OIDC bearer tokens and three permissions

Status: accepted
Date: 2026-11-30

## Context

ADR-0002 removed the 2024 login endpoint and said how authentication would come back: OIDC bearer tokens through `quarkus-oidc`, with tests that prove 401 for a missing token and 403 for a wrong role, and no auth code until those tests exist. Issues 5 and 10 are the 2024 versions of the same wish: a JWT filter in front of the payment code, an IP blacklist, and a way to say which permission may do which operation, kept configurable.

## Decision

1. The service **validates** OIDC bearer tokens and never issues them. Who issues them is the identity provider's business.
2. In production the issuer and the audience have no defaults: `OIDC_ISSUER_URL` and `OIDC_AUDIENCE` must be set, or the service does not start. A token is accepted only if its signature checks out against the issuer's keys, it has not expired, it comes from that issuer and it was meant for this audience.
3. There are three permissions, and they are the only thing an endpoint asks for:
   - `payments:read`: `GET /payments` and `GET /payments/{id}`
   - `payments:write`: `POST /payments`
   - `payments:refund`: `POST /payments/{id}/refund`

   A client that creates payments cannot read them, and the other way round. That is on purpose: a checkout does not need to read the ledger, and a reporting tool must not be able to charge.
4. The mapping from operation to permission is configuration, not code: `quarkus.http.auth.permission.*` in `application.properties`. The **names** of the permissions are configuration too (`payment.security.role.read`, `.create`, `.refund`), so they can be set to the groups the identity provider already has. Where the token keeps its roles is `payment.security.roles-claim` (`roles` by default; Keycloak uses `realm_access/roles`, Okta `groups`).
5. Anything not listed needs a valid token and no permission: the OpenAPI document, for example. Health checks and metrics (`/q/health`, `/q/metrics`) need no token, because the platform that reads them has none.
6. 401 means the service does not know who is asking (no token, or a bad one), 403 means it knows and the answer is no. A bad token is never a 403.
7. In `quarkus:dev` there is no issuer and no checks, and no Keycloak container is started. That is the only place security is off by default. `docker-compose.yml` switches it off with five explicit settings and a comment that says LOCAL ONLY; the Helm chart does not.

## What I did not do, and why

- **No IP blacklist.** The 2024 issue wanted the component to check the client's IP. A service behind a gateway sees the gateway's address, and the header that carries the real one (`X-Forwarded-For`) is written by whoever sent the request unless a trusted proxy overwrites it. Checking it here would look like protection without being any. Blocking addresses is the job of the gateway or the firewall that can see the connection.
- **No own token endpoint, no users, no passwords.** That was the 2024 mistake.
- **No per-object rules** ("this client may only read its own payments"). Tokens here say what a client may do, not whose payments it may touch. If the service ever serves several merchants, that needs a merchant id in the token and on the payment: a decision of its own.
- **No problem details on 401 and 403.** They are produced by the security layer before the REST code runs, so they have the standard status and headers (`WWW-Authenticate` on a 401) and no body. The README says every error *the service itself* produces is `application/problem+json`.

## How it is tested

`SecurityIT` runs against the real service with tokens the tests sign themselves, with a key pair generated when the run starts (nothing is committed, so no key sits in the repository):

- No token on every endpoint: 401.
- A token that is bad in one specific way (expired, wrong issuer, wrong audience, signed by another key, not a token at all) on every endpoint: 401, never 403.
- A valid token with no permission: 403 everywhere.
- Each permission alone does what it names and nothing else: read reads, write creates, refund refunds.
- Health and metrics are open; the OpenAPI document needs a token.

I loosened three things on purpose and watched `SecurityIT` fail each time: the create permission opened to any authenticated client (three tests failed), the audience no longer checked (the bad token test failed), and all of `/q/*` made public (the platform endpoints test failed). All the other integration tests send a token with all three permissions.

I also started the service in dev mode and in `docker compose` and called it without a token: both accept it, as intended.

## Costs

- The service is only as safe as the identity provider and the keys it trusts. Rotating keys is the issuer's job; the service fetches them from the issuer's discovery document.
- A token with the `payments:write` permission can create as many payments as it likes. Rate limits belong at the gateway.
- The first request after a start needs the issuer to be reachable to fetch its keys.
- Everything unverified: I tested against tokens signed with a local key and the public key set in configuration. I did not test against a real identity provider, discovery, or key rotation from here.
