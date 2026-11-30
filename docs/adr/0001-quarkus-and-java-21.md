# ADR-0001: Rebuild on Quarkus and Java 21

Status: accepted
Date: 2026-11-29

## Context

The 2024 version of this service was Spring Boot 3.3 on Java 17. It worked as a sketch, but the main flow was never finished (the payment method was hard coded to `null` with a TODO), the schema came from `ddl-auto=update`, and there was one real unit test. Most of the code had to be rewritten either way. The old version is kept under the tag `legacy-2024`.

So the real question was which stack to rewrite on, not whether to migrate.

## Decision

Quarkus 3.27 (an LTS line) on Java 21, with Hibernate ORM Panache, Liquibase and Micrometer.

Why:

- It is the stack I use most today, and a reference project should show how I actually build things, not how I built them two years ago.
- Dev Services start Postgres in Docker for `quarkus:dev` and for tests with no configuration. That gives Testcontainers based integration tests for free, and a new reader can run the service with one command.
- Liquibase and Micrometer are first class extensions. No glue code.
- Startup is fast and memory is low, which matters when a payment service runs as several small replicas.

## What I gave up

Spring Boot has the bigger community, and most Java developers reading this will know it better. Everything here could be written in Spring with the same layout: the domain and application layers do not import Quarkus at all (see ADR-0003), so the framework only shows up in the adapters. If you want to port it, that is where to look.

## Consequences

- Java 21 is the minimum. Records and sealed interfaces are used in the domain.
- The Spring Security and JWT code is gone. ADR-0002 explains why.
