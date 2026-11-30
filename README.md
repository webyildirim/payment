# payment

A small payment service in Java 21 and Quarkus. It takes a payment request, charges a card through a provider, and lets you refund it. It is built the way I would build the real thing, and it is small enough to read in an evening.

I wrote the first version in 2024. It was a sketch: the main flow was never finished, the schema came from Hibernate's `ddl-auto`, and there was one real test. In late 2026 I rebuilt it from scratch as a reference project. The old code is still there under the tag `legacy-2024` if you want to compare.

## Why it exists

Most payment examples stop at "save a row, call an API". The hard parts of a payment service are the ones in between: the client that retries, the provider that times out, the process that dies after the card was charged but before we wrote that down. This repository is about those parts. If you are a Java developer and want to see one way to handle them, with tests that prove it, this is for you. Take it, run it, change it.

## Run it

You need Docker and Java 21.

```
./mvnw quarkus:dev
```

That is it. Quarkus starts a throwaway Postgres in Docker, applies the migrations and serves the API on port 8080 with live reload. Swagger UI is at http://localhost:8080/q/swagger-ui.

If you want the production build in containers instead:

```
docker compose up --build
```

Then make a payment:

```
curl -i -X POST localhost:8080/payments \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: order-1001-attempt-1' \
  -d '{"amount": "49.90", "currency": "EUR", "paymentMethodToken": "tok_visa", "externalReference": "ORD-1001"}'
```

You get `201` and status `PENDING`. A second later `GET /payments/{id}` shows `SUCCEEDED`. Send the same request again and you get `200` with the same payment, not a second charge.

To run it on Kubernetes, see the [Helm chart](deploy/helm/payment/README.md).

If you only kept your own order number, ask for the payments that carry it:

```
curl 'localhost:8080/payments?externalReference=ORD-1001'
```

You get the attempts for that order, newest first, in `items`, with `hasNext` telling you whether to ask for the next `page`. To see what came in during a period, give a time range instead (or as well):

```
curl 'localhost:8080/payments?createdFrom=2026-11-30T00:00:00Z&createdTo=2026-12-01T00:00:00Z'
```

The sandbox provider reacts to the card token, the way provider test cards do: `tok_decline` is declined, `tok_flaky` fails once and then succeeds, `tok_unavailable` never answers, and `tok_refund_reject` can be charged but not refunded. Anything else is approved.

| Endpoint | What it does |
|---|---|
| `POST /payments` | Create a payment. Needs an `Idempotency-Key` header. Takes an optional `externalReference`, your own order number. |
| `GET /payments/{id}` | Read a payment. |
| `GET /payments?externalReference=…&createdFrom=…&createdTo=…` | A list, newest first, with `page` and `size` (1 to 100). Give at least one filter; they combine. `createdFrom` is inclusive, `createdTo` exclusive. |
| `POST /payments/{id}/refund` | Refund a succeeded payment in full. |
| `GET /q/health` | Liveness and readiness, including the database. |
| `GET /q/metrics` | Prometheus metrics. |

Every error the service itself produces is `application/problem+json` (RFC 9457) with a stable `type` such as `urn:problem:idempotency-key-reused`. The two exceptions are 401 and 403: they come from the security layer before the REST code runs and carry the standard status and headers, with no body.

## Security

Every endpoint except the health checks and the metrics needs a bearer token from an OIDC identity provider: `Authorization: Bearer <token>`. The service checks the token's signature, its expiry, its issuer and its audience; it never issues tokens. There are three permissions, and a token carries the ones its client needs:

| Permission | Allows |
|---|---|
| `payments:read` | `GET /payments`, `GET /payments/{id}` |
| `payments:write` | `POST /payments` |
| `payments:refund` | `POST /payments/{id}/refund` |

A checkout can create payments without being able to read them, and a reporting tool can read without being able to charge. **401** means the service does not know who is asking (no token, an expired one, one from another issuer or audience, a bad signature); **403** means it knows, and the answer is no. A bad token is never a 403.

`./mvnw quarkus:dev` and `docker compose up` run without authentication so that the examples above work as written. Nothing else does: in production the service refuses to start without `OIDC_ISSUER_URL` and `OIDC_AUDIENCE`. The names of the permissions and where the token keeps its roles are settings, so they can match the groups your identity provider already has (see Configuration). [ADR-0011](docs/adr/0011-oidc-bearer-tokens-and-permissions.md) says what is not done, such as an IP blocklist, which belongs at the gateway.

## Errors

Switch on `type`, not on `title` or `detail`: the type is stable, the text is for humans and may change.

| `type` | Status | When |
|---|---|---|
| `urn:problem:validation` | 400 | A field is missing or malformed, in the body or in the query: `size` outside 1 to 100, a time that is not ISO-8601, an empty time range, or a list asked for without any filter (field `filter`). The `errors` array names each field. |
| `urn:problem:idempotency-key-invalid` | 400 | `Idempotency-Key` is missing, empty, longer than 100 characters, or not printable ASCII. |
| `urn:problem:payment-not-found` | 404 | No payment with that id. |
| `urn:problem:illegal-transition` | 409 | The payment is not in a state that allows this, for example refunding a payment that has not succeeded. |
| `urn:problem:invalid-payment` | 422 | The request parses but is not a valid payment: an amount that is zero, negative or has too many decimals, an unknown currency (or one without a minor unit), or an empty payment method token. |
| `urn:problem:idempotency-key-reused` | 422 | The same `Idempotency-Key` came with a different request body. |
| `about:blank` | as sent | An error from the framework itself, such as broken JSON (400), an unknown path (404) or a wrong content type (415). The status is in the body. |
| `urn:problem:internal` | 500 | Something unexpected. The details are in the log, never in the response. |

## Configuration

In development and tests there is nothing to configure: Quarkus starts a throwaway Postgres. In production the service needs five variables.

| Variable | What it is |
|---|---|
| `DB_URL` | JDBC URL of the Postgres database, for example `jdbc:postgresql://db:5432/payment`. |
| `DB_USER` | Database user. |
| `DB_PASSWORD` | Database password. |
| `OIDC_ISSUER_URL` | The identity provider's issuer URL. The service fetches the keys it verifies tokens with from its discovery document. No default: it does not start without it. |
| `OIDC_AUDIENCE` | The audience a token must have been issued for. No default either. |

The outbox poller (see "How it is built") has defaults that suit a single replica. Every setting can be overridden with an environment variable: upper case, dots and dashes become underscores (`payment.relay.batch-size` is `PAYMENT_RELAY_BATCH_SIZE`).

| Setting | Default | What it does |
|---|---|---|
| `payment.relay.interval` | `1s` | How often each replica looks for due rows. |
| `payment.relay.batch-size` | `20` | How many rows one poll claims. |
| `payment.relay.lease` | `30s` | How long a claimed row belongs to the poller that took it. It must be longer than your slowest provider call, or two pollers can call the provider for the same payment. |
| `payment.relay.first-retry-delay` | `2s` | Wait after the first attempt that got no answer. It doubles each time. |
| `payment.relay.max-retry-delay` | `5m` | The cap for that doubling. |
| `payment.relay.max-attempts` | `10` | After this many attempts without an answer the row is marked dead, the payment stays `PENDING`, and `payment.outbox.dead` goes up. |

A job removes finished outbox rows once they are old enough (ADR-0009). Rows that were given up on are never removed.

| Setting | Default | What it does |
|---|---|---|
| `payment.cleanup.interval` | `1h` | How often the cleanup runs. |
| `payment.cleanup.outbox-retention` | `30d` | How long a finished outbox row is kept. |
| `payment.cleanup.batch-size` | `1000` | How many rows one delete removes. `payment.outbox.cleaned` counts them. |

Every payment is also expressed in a default currency, for reporting (ADR-0010). The response carries `amountInDefault`, `defaultCurrency`, `fxRate` and `fxRateDate`, or nulls when no rate was available. A payment never fails because of a rate.

| Setting | Default | What it does |
|---|---|---|
| `payment.fx.default-currency` | `EUR` | The currency every payment is also expressed in. |
| `payment.fx.source` | `ecb` | `ecb` reads the European Central Bank's daily file, `sandbox` uses fixed rates and needs no network. `quarkus:dev` and the tests use the sandbox. |
| `payment.fx.ecb-url` | the ECB's daily file | Where the rates come from. |
| `payment.fx.refresh-interval` | `6h` | How often the rates are refreshed. A failed refresh keeps the old ones. |
| `payment.fx.max-age` | `4d` | Rates older than this are not used. The bank publishes on working days. |

The names of the three permissions and where a token keeps its roles (ADR-0011):

| Setting | Default | What it does |
|---|---|---|
| `payment.security.role.read` | `payments:read` | The role that may read payments. |
| `payment.security.role.create` | `payments:write` | The role that may create them. |
| `payment.security.role.refund` | `payments:refund` | The role that may refund them. |
| `payment.security.roles-claim` | `roles` | The claim that holds the roles: `roles` for Azure and Entra, `realm_access/roles` for Keycloak, `groups` for Okta. |

The HTTP port is 8080 (`quarkus.http.port`).

## How it is built

A payment moves through a small state machine:

```
PENDING ──> SUCCEEDED ──> REFUND_PENDING ──> REFUNDED
   │            ^               │
   v            └───────────────┘  refund rejected
DECLINED
```

There is no `FAILED`. If the provider does not answer, we do not know whether the card was charged, so the payment stays `PENDING` and the call is retried with the same reference until we get a real answer.

The code is split into four kinds of packages:

```
domain           Payment, Money, PaymentStatus. Plain Java, no framework.
application      Use cases and the ports they need (PaymentRepository, PaymentProvider, OutboxRepository).
adapter.in       REST resource, outbox poller.
adapter.out      Postgres, sandbox provider.
```

ArchUnit checks those boundaries on every build. The domain cannot import anything outside `java.*`, and the adapters cannot call each other.

Creating a payment never talks to the provider. It writes the payment and an outbox row in one transaction and returns. A poller claims due rows with `FOR UPDATE SKIP LOCKED`, calls the provider with no transaction open, and writes the answer in a second short transaction. Several replicas can poll at once. If one dies halfway, its lease runs out and another one finishes the job with the same idempotency reference.

The stack is Quarkus 3.27 (LTS), Hibernate ORM with Panache, Liquibase, Micrometer and Postgres 16.

## Design decisions

Each one is a short ADR with the date and the reason, including what I gave up.

1. [Rebuild on Quarkus and Java 21](docs/adr/0001-quarkus-and-java-21.md)
2. [No authentication inside the service, for now](docs/adr/0002-no-authentication-in-the-service.md) (superseded by 11)
3. [Ports and adapters, checked by ArchUnit](docs/adr/0003-ports-and-adapters.md)
4. [Liquibase owns the schema, Hibernate only validates it](docs/adr/0004-liquibase-owns-the-schema.md)
5. [Idempotency keys live on the payment row](docs/adr/0005-idempotency-keys-on-the-payment-row.md)
6. [Provider calls go through a transactional outbox](docs/adr/0006-provider-calls-through-a-transactional-outbox.md)
7. [An external reference on the payment, and a lookup by it](docs/adr/0007-external-reference-and-lookup.md)
8. [List payments by creation time](docs/adr/0008-list-by-creation-time.md)
9. [Cleanup of finished outbox rows](docs/adr/0009-cleanup-of-finished-outbox-rows.md)
10. [The value of a payment in a default currency](docs/adr/0010-value-in-a-default-currency.md)
11. [OIDC bearer tokens and three permissions](docs/adr/0011-oidc-bearer-tokens-and-permissions.md)

I also ran every query through `EXPLAIN ANALYZE` on a million rows: [the query review](docs/query-review.md).

## Tests

```
./mvnw verify
```

Unit tests (`*Test`) run in milliseconds with no Docker: the state machine, money, idempotency and the outbox relay, against small in-memory fakes. Integration tests (`*IT`) boot the service against a real Postgres from Testcontainers, through Quarkus Dev Services, and go through HTTP. CI runs the same command on every pull request.

For the rules that matter most I reverted the fix and watched the test fail before I trusted it. The commit messages and ADRs say which ones. One honest result from that: the test that fires ten parallel requests with the same key stayed green even with the race handling removed, because the window is too small to hit over HTTP. The race is proven by two deterministic tests instead, and the HTTP one is kept as a smoke test.

## What it does not do

It is a reference, not a product. On purpose, it does not have:

- Isolation between merchants, rate limits or an IP blocklist. A token says what a client may do, not whose payments it may touch, and blocking addresses or counting requests is the gateway's job. ([ADR-0011](docs/adr/0011-oidc-bearer-tokens-and-permissions.md))
- A real provider. The sandbox lives in memory. A real one is another adapter behind `PaymentProvider`.
- Partial refunds, captures separate from authorisation, or charging in a currency other than the one the client asked for. The value in a default currency is a figure for reporting only ([ADR-0010](docs/adr/0010-value-in-a-default-currency.md)).
- Reconciliation. A payment whose outbox row died after ten attempts stays `PENDING` until someone checks with the provider. There is a metric for it, not a job.
- Webhooks to the merchant. The client polls.
- Expiry of idempotency keys. They live as long as the payment, on purpose ([ADR-0009](docs/adr/0009-cleanup-of-finished-outbox-rows.md)).

## How I work

I have written Java for about twenty years, mostly on backend systems where a wrong number costs someone money. A few habits came out of that, and this repository follows them.

I measure before I believe. A statement about the system, mine included, is a guess until a test or a query says so. When a test passes, I want to have seen it fail first, otherwise I do not know that it tests anything. The same goes for CI: before I trusted the pipeline here I broke a test on purpose and watched the build go red.

I write decisions down with the date and the reason, and I keep the old ones. Six months later, "why is it like this" should have an answer that is not "ask whoever wrote it".

I keep things small. One table and one query instead of a message broker, until the numbers say otherwise. No security code that only looks like security. When I leave something out, I say so in the README instead of hoping nobody notices.

None of this is new. It is just easy to skip when there is a deadline, and the cost shows up later, usually in production.

## License

Apache 2.0. See [LICENSE](LICENSE).
