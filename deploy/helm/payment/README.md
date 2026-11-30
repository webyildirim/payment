# payment Helm chart

Deploys the payment service from this repository. It renders a Deployment, a Service, a ServiceAccount and a ConfigMap. An Ingress and a HorizontalPodAutoscaler are available and off by default. The chart adds no CRDs.

## Before you install

1. There is no published image yet. Build one from the `Dockerfile` in the repository root, push it to a registry you control and set `image.repository`. The tag defaults to the chart `appVersion`, which is the version in `pom.xml`. There is no `latest`.
2. Create a Secret with the database settings. The chart never holds a password, and the render fails with a message if `database.existingSecret` is empty.

```
kubectl create secret generic payment-db \
  --from-literal=DB_URL='jdbc:postgresql://db:5432/payment' \
  --from-literal=DB_USER=payment \
  --from-literal=DB_PASSWORD='...'
```

```
helm install payment deploy/helm/payment \
  --set image.repository=registry.example.com/payment \
  --set database.existingSecret=payment-db
```

If your Secret uses other key names, set `database.urlKey`, `database.userKey` and `database.passwordKey`.

## Security

The service validates OIDC bearer tokens and does not start without an issuer and an audience ([ADR-0011](../../../docs/adr/0011-oidc-bearer-tokens-and-permissions.md)), so `oidc.issuerUrl` and `oidc.audience` are required and the render fails without them. Health checks and metrics stay open for the platform. The three permission names and the claim that holds the roles are values, so they can match your identity provider's groups. `ingress.enabled` is `false` by default: TLS, rate limits and blocking addresses are the job of whatever sits in front of the service, and the chart creates no TLS secrets.

The `Dockerfile` runs the service as user 1001, so the pod runs as non-root with a read-only root filesystem, no capabilities and the default seccomp profile. The JVM writes to `/tmp`, which is an `emptyDir`.

## Replicas

The default is two replicas. Several outbox pollers can run at once because they claim rows with `FOR UPDATE SKIP LOCKED` and skip each other's rows ([ADR-0006](../../../docs/adr/0006-provider-calls-through-a-transactional-outbox.md)). Liquibase migrates at start, and it takes a lock in the database, so replicas starting together wait for each other instead of clashing.

## Probes and metrics

Quarkus serves `/q/health/started`, `/q/health/live` and `/q/health/ready` on port 8080, and the chart uses them for the startup, liveness and readiness probes. Prometheus metrics are at `/q/metrics`. Set `metrics.podAnnotations=true` to add `prometheus.io/*` annotations to the pods. A `ServiceMonitor` is not included.

## Values

| Value | Default | What it does |
|---|---|---|
| `image.repository` | none, required | Image repository. |
| `image.tag` | chart `appVersion` | Image tag. |
| `database.existingSecret` | none, required | Secret with the database URL, user and password. |
| `database.urlKey`, `userKey`, `passwordKey` | `DB_URL`, `DB_USER`, `DB_PASSWORD` | Key names inside that Secret. |
| `oidc.issuerUrl` | none, required | `OIDC_ISSUER_URL`: the identity provider's issuer. |
| `oidc.audience` | none, required | `OIDC_AUDIENCE`: the audience of tokens meant for this service. |
| `oidc.rolesClaim` | `roles` | `PAYMENT_SECURITY_ROLES_CLAIM`: `roles`, `realm_access/roles` or `groups`. |
| `oidc.roles.read`, `create`, `refund` | `payments:read`, `payments:write`, `payments:refund` | The names of the three permissions. |
| `cleanup.interval`, `outboxRetention`, `batchSize` | `1h`, `30d`, `1000` | The outbox cleanup (ADR-0009). |
| `fx.defaultCurrency` | `EUR` | The default currency payments are also expressed in (ADR-0010). |
| `fx.source` | `ecb` | `ecb` needs outbound HTTPS to the ECB; `sandbox` is fixed made-up rates, for tests only. |
| `fx.ecbUrl`, `refreshInterval`, `maxAge` | service default, `6h`, `4d` | See the service README. |
| `replicaCount` | `2` | Ignored when `autoscaling.enabled` is true. |
| `relay.interval` | `1s` | `PAYMENT_RELAY_INTERVAL` |
| `relay.batchSize` | `20` | `PAYMENT_RELAY_BATCH_SIZE` |
| `relay.lease` | `30s` | `PAYMENT_RELAY_LEASE`. Must be longer than your slowest provider call. |
| `relay.firstRetryDelay` | `2s` | `PAYMENT_RELAY_FIRST_RETRY_DELAY` |
| `relay.maxRetryDelay` | `5m` | `PAYMENT_RELAY_MAX_RETRY_DELAY` |
| `relay.maxAttempts` | `10` | `PAYMENT_RELAY_MAX_ATTEMPTS` |
| `ingress.enabled` | `false` | See Security above. |
| `autoscaling.enabled` | `false` | CPU based HorizontalPodAutoscaler. |
| `metrics.podAnnotations` | `false` | `prometheus.io/*` pod annotations. |
| `resources` | 250m CPU, 512Mi memory request, 768Mi memory limit | No CPU limit on purpose: it throttles the JVM at start. |

The relay defaults equal those in `src/main/resources/application.properties`. `values.yaml` has the rest (probes, security contexts, scheduling).

## Checks

`.github/workflows/helm.yml` runs `helm lint --strict`, renders the chart with `ci-values.yaml` and validates the output with kubeconform. The chart has not been applied to a real cluster.
