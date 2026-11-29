# ADR-0003: Ports and adapters, checked by ArchUnit

Status: accepted
Date: 2026-11-29

## Context

In the 2024 version, services, entities, API models and the provider client all reached into each other. To understand one payment you had to read most of the codebase. Layering by convention does not last: the first deadline puts a repository call in a controller.

## Decision

Four kinds of packages under `com.webyildirim.payment`:

- `domain`: the payment, money and the status rules. Plain Java. It imports nothing outside `java.*`.
- `application`: the use cases, and the ports (interfaces) they need from the outside world, such as `PaymentRepository` and `PaymentProvider`. It may use the Jakarta annotations for injection and transactions, because those are standard APIs and not a framework choice. It does not import Quarkus, Hibernate, JAX-RS or JPA. Micrometer is allowed for metrics, the same way a logging facade would be: it is a vendor neutral API, and wrapping it in a port of my own would add code without adding a choice.
- `adapter.in.*`: things that call the application. The REST resource, the scheduler.
- `adapter.out.*`: things the application calls through a port. Postgres, the payment provider.

Adapters do not call each other. The REST resource does not touch the database directly.

`ArchitectureTest` checks these rules on every build. A rule is added in the same change that adds the layer it protects, so no rule ever passes because it matched nothing.

## Consequences

- There is some mapping code: the JPA entity and the REST DTO are separate from the domain `Payment`. I accept that. The mapping is boring and easy to test, and it means a database column rename never leaks into the API.
- Unit tests for the use cases run without Quarkus, against small in-memory fakes of the ports. They take milliseconds.
- I did break the domain rule on purpose once (a logger import in the domain package) to watch the test fail before trusting it.
