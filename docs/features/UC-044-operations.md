# Operations: health, metrics, alerts and traces

> **Use cases:** UC-044, UC-045, UC-046, UC-047 · **Requirements:** FR-OPS-01 to FR-OPS-04 · **Status:** COMPLETED
> **Key code:** [ObservationConfig](../../src/main/java/com/roulette/food_app/config/ObservationConfig.java), [TraceIdFilter](../../src/main/java/com/roulette/food_app/config/TraceIdFilter.java), [application.properties](../../src/main/resources/application.properties), [observability](../../observability/README.md)

## Overview

Operators can tell whether a server is healthy, how the app is doing, and why one request was slow. A platform such as Kubernetes uses the health status to send users only to working servers (FR-OPS-01). Dashboards show latency, traffic, errors and saturation, and what users do (FR-OPS-02), alerts report problems within minutes (FR-OPS-03), and every request can be looked up by its trace ID (FR-OPS-04).

## How to use it

### Health

| Path | Meaning |
|---|---|
| `/actuator/health/liveness` | The app is running. If not, restart it |
| `/actuator/health/readiness` | The app accepts requests. If not, send them elsewhere |
| `/actuator/health` | Includes PostgreSQL and Redis |

They are public and show the status without details. All other actuator endpoints need a login.

```bash
curl http://localhost:8080/actuator/health/readiness
```

```json
{"status":"UP"}
```

### Dashboards and alerts

```bash
docker compose --profile observability up -d
OTLP_ENABLED=true sh mvnw spring-boot:run
```

Grafana is at <http://localhost:3000>. The [observability guide](../observability-guide.md) explains the dashboards with examples, and [observability/README.md](../../observability/README.md) what production needs.

| Alert | Fires when |
|---|---|
| Many requests fail | More than 5% of requests fail |
| Requests are slow | The slowest 1% take over a second |
| Votes are slow | The slowest 1% of votes take over 300 ms |
| Notifications were given up | A notification was set aside |
| A server stopped | Fewer servers report than usual |
| Requests wait for a database connection | All connections of a server are in use, and requests queue up |
| PostgreSQL is running out of connections | More than 80% of `max_connections` are in use |
| Redis is running out of memory | More than 80% of `maxmemory` are in use |

### Find one request

Every response has an `X-Trace-Id` header, and the log lines of that request contain the same ID. In Grafana, open *Explore*, choose *Tempo* and enter it, or click a trace on the dashboard *Logs and traces*. The trace shows the time spent in the app, in each PostgreSQL query and in each Redis command.

## How it works

```mermaid
sequenceDiagram
    participant C as Client
    participant A as App
    participant O as OpenTelemetry collector
    participant G as Grafana

    C->>A: request, optionally with a traceparent header
    A->>A: Micrometer starts or continues a trace
    A->>A: time the request, its queries and Redis commands
    A-->>C: response with X-Trace-Id
    A->>O: traces
    A->>O: logs with their trace ID
    A->>O: metrics, every 15 seconds
    G->>G: ask the exporters of PostgreSQL and Redis, every 15 seconds
    G->>G: evaluate the alerts every 30 seconds
```

1. **Spring Boot and Micrometer** measure requests, database queries, Redis commands, the JVM, Tomcat and the connection pool. `RequestQueueMetrics` adds the requests that wait for a thread, which Tomcat doesn't report. `RequestDurationFilter` measures the total time of a request, including that wait; `QueueTimingProtocol` notes when it began.
2. **`ObservationConfig`** leaves out health checks and background jobs. They would produce nearly all traces and distort the error rate.
3. **`TraceIdFilter`** adds the trace ID to every response, including those that Spring Security rejects.
4. **`BusinessMetrics`** counts sign-ups, votes, rounds and payments, but only once their transaction is committed. **`BacklogMetrics`** reports open rounds and waiting notifications, read by a background job.
5. **`LogExportConfig`** sends the log lines with the ID of their trace.
6. **A caller's `traceparent` header** is continued, so the app's part appears in the caller's trace.

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| The app sends its data (OTLP) | A server that collects it | Metrics and traces take the same way, and no endpoint has to be opened | A stopped server is noticed only by its silence |
| Business numbers are counted in the app | Queries on the database for each graph | Costs nothing, and works per minute | Totals since the beginning come from PostgreSQL's estimates |
| The start of the wait is noted in Tomcat's own queued task | Replace the thread pool with one that measures | Tomcat's thread metrics keep working | Extends internal classes of Tomcat, so check it when Tomcat is upgraded |
| Exporters for PostgreSQL and Redis | The app measures them | They still report when the app is down | Two more containers |
| "A server stopped" compares with the last 15 minutes | A fixed number of servers | Works for any number, and doesn't fire during rolling updates | Needs a few minutes of history |
| Sending is off by default | On | Nothing to receive the data exists on a developer's machine | Has to be turned on per environment |

## Configuration

| Variable | Default | Meaning |
|---|---|---|
| `OTLP_ENABLED` | `false` | Sends metrics, traces and logs |
| `OTLP_ENDPOINT` | `http://localhost:4318` | Address of the collector |
| `TRACING_SAMPLING` | `1.0` | Share of requests that are traced |

`HOSTNAME`, which Kubernetes sets to the name of the pod, tells the servers apart.

## Testing

| Use case | Tests |
|---|---|
| UC-044 | [OperationsTests](../../src/test/java/com/roulette/food_app/config/OperationsTests.java) `healthIsPublicAndCoversTheDatabaseAndRedis`, `serverThatStopsTakingTrafficReportsItselfNotReady`, `otherOperationalEndpointsAreNotPublic` |
| UC-045 | `fourGoldenSignalsAreMeasured`, `logoutIsMeasuredUnderItsRoute`, `healthChecksAreNeitherMeasuredNorTraced` |
| UC-045, business numbers | [BusinessMetricsTests](../../src/test/java/com/roulette/food_app/service/BusinessMetricsTests.java) |
| UC-045, waiting requests | [RequestQueueMetricsTests](../../src/test/java/com/roulette/food_app/config/RequestQueueMetricsTests.java) |
| UC-045, total time | [RequestDurationFilterTests](../../src/test/java/com/roulette/food_app/config/RequestDurationFilterTests.java) |
| UC-046 | None. Tried by hand: a stopped server was reported in under 2 minutes, a database outage in under 4, a locked table in about 1 |
| UC-047 | `responseNamesItsTraceAndContinuesTheCallersTrace` |

```bash
sh mvnw test -Dtest=OperationsTests
```

## Limitations and future work

- Alerts reach people only once Grafana has a contact point, such as email.
- The app is a single service, so a trace covers the app, PostgreSQL and Redis. Another service would appear if it passes on `traceparent`.
- CPU and memory of the containers are only measured in Kubernetes.
- While PostgreSQL is down, requests that need it wait up to 30 seconds before they fail.

## Related

- [Requirements](../requirements.md): UC-044 to UC-047
- [PRD](../PRD.md): section 6.11, Operations
- [Voting and live results](UC-019-voting-and-live-results.md), [Notifications](UC-030-notifications.md)

## History

- 2026-12-26 · UC-044 to UC-047 · first version
- 2026-12-26 · UC-045 to UC-047 · dashboards for business, JVM and Tomcat, PostgreSQL and Redis; logs; three more alerts
