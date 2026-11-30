# Architecture decision records

One file per decision: the context, what was decided, and what it costs. An ADR is never rewritten after the fact. If a decision changes, a new ADR replaces it and the old one gets `Status: superseded by ADR-00NN`.

| ADR | Decision | Date |
|---|---|---|
| [0001](0001-quarkus-and-java-21.md) | Rebuild on Quarkus and Java 21 | 2026-11-29 |
| [0002](0002-no-authentication-in-the-service.md) | No authentication inside the service, for now (superseded by 0011) | 2026-11-29 |
| [0003](0003-ports-and-adapters.md) | Ports and adapters, checked by ArchUnit | 2026-11-29 |
| [0004](0004-liquibase-owns-the-schema.md) | Liquibase owns the schema, Hibernate only validates it | 2026-11-29 |
| [0005](0005-idempotency-keys-on-the-payment-row.md) | Idempotency keys live on the payment row | 2026-11-29 |
| [0006](0006-provider-calls-through-a-transactional-outbox.md) | Provider calls go through a transactional outbox | 2026-11-29 |
| [0007](0007-external-reference-and-lookup.md) | An external reference on the payment, and a lookup by it | 2026-11-30 |
| [0008](0008-list-by-creation-time.md) | List payments by creation time | 2026-11-30 |
| [0009](0009-cleanup-of-finished-outbox-rows.md) | Cleanup of finished outbox rows | 2026-11-30 |
| [0010](0010-value-in-a-default-currency.md) | The value of a payment in a default currency | 2026-11-30 |
| [0011](0011-oidc-bearer-tokens-and-permissions.md) | OIDC bearer tokens and three permissions | 2026-11-30 |
