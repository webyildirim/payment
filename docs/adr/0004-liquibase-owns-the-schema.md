# ADR-0004: Liquibase owns the schema, Hibernate only validates it

Status: accepted
Date: 2026-11-29

## Context

The 2024 version let Hibernate create and alter tables at startup (`ddl-auto=update`). That is fine for a demo and dangerous anywhere else. It never drops a column, it guesses types, and nobody can review what it will do to a production database before it does it. The datasource password was also committed in `application.properties`.

## Decision

- Every schema change is a Liquibase changeset under `src/main/resources/db/changes/`, one file per change, applied at startup.
- A changeset that has run somewhere is never edited. A fix is a new changeset.
- Hibernate runs with `schema-management.strategy=validate`. If an entity does not match the tables, the service refuses to start. I renamed one entity column on purpose to see this happen: the integration tests failed with `Schema-validation: missing column`.
- Rules that protect money live in the database too, as check constraints (amount above zero, known status values). Code has bugs; the constraint is the last line.
- No credentials in the repository. Production reads `DB_URL`, `DB_USER` and `DB_PASSWORD` from the environment. Dev and test use Postgres started by Quarkus Dev Services, so there is no password to configure at all.

## Consequences

- Adding a column means writing a changeset and an entity field in the same change. The integration tests catch it if you forget one of them.
- Rolling back the code must still work on the migrated schema, so changes should be additive: add a column first, stop using the old one later, drop it last.
