# ADR-0002: No authentication inside the service, for now

Status: superseded by ADR-0011
Date: 2026-11-29

## Context

The 2024 version had a JWT login endpoint. The users were hard coded, the signing key was generated at startup (so every restart logged everyone out), and a wrong password returned HTTP 200 with the text "Invalid username or password". It looked like security without being security.

## Decision

I removed it. The service has no authentication of its own.

In the setups I have worked in, a payment service sits behind a gateway or a service mesh that handles identity (OAuth2 tokens, mTLS between services). Building a second, weaker version inside the service adds code that has to be maintained and tested, and gives a false sense that the endpoint is protected.

## Consequences

- Do not expose this service to the internet as it is. The README says so too.
- When I add authentication, it will be OIDC bearer tokens through `quarkus-oidc`, with tests that prove 401 for a missing token and 403 for a wrong role. Until those tests exist, there is no auth code at all.
