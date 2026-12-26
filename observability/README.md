# Observability

The app measures itself with Micrometer and sends metrics, traces and logs over OTLP. This folder
holds what an operator needs on the other side: dashboards and alerts for Grafana.

New here? Read the [observability guide](../docs/observability-guide.md). It explains the
dashboards with examples.

| File | Contents |
|------|----------|
| `dashboards/home.json` | Start page: the state of everything, with links |
| `dashboards/business.json` | Sign-ups, votes, rounds, payments and notifications |
| `dashboards/food-app.json` | Latency, traffic, errors and saturation, per route and per server (UC-045) |
| `dashboards/jvm.json` | Memory, garbage collection, Tomcat threads and database connections |
| `dashboards/postgres.json`, `redis.json` | The databases, including CPU and memory of their pods |
| `dashboards/logs.json` | Logs and traces (UC-047) |
| `alerts.yaml` | Alerts (UC-046), listed in [Operations](../docs/features/UC-044-operations.md) |
| `dashboards.yaml` | Tells Grafana where the dashboards are |
| `prometheus.yaml` | Collects the metrics of PostgreSQL and Redis from their exporters |

## Try it locally

Start Grafana, with Prometheus for metrics, Tempo for traces and Loki for logs, next to the other
containers:

```bash
docker compose --profile observability up -d
```

Then start the app with `OTLP_ENABLED=true`, for example from `.env`. Grafana is at
<http://localhost:3000>. Metrics arrive every 15 seconds. CPU and memory of the pods are only
available in Kubernetes.

PostgreSQL loads `pg_stat_statements` for the list of the most expensive queries. Run
`docker compose up -d` once to restart a container that was created before.

## Follow one request

Every response has the header `X-Trace-Id`, and every log line of that request contains the same
ID. Click a trace on the dashboard *Logs and traces*, or open *Explore*, choose *Tempo* and enter the
ID. The trace shows how long each
query to PostgreSQL, each Redis command and the app itself took. A service that calls the app with
a `traceparent` header finds its own part in the same trace.

Background jobs and health checks are not traced; see `ObservationConfig`.

## In production

| Variable | Meaning |
|----------|---------|
| `OTLP_ENABLED` | `true` sends metrics, traces and logs |
| `OTLP_ENDPOINT` | Address of an OpenTelemetry collector, without `/v1/...` |
| `TRACING_SAMPLING` | Share of requests to trace, from 0 to 1. The default 1 traces all of them |

- Copy the dashboards and alerts to the Grafana that receives the data. They expect its data sources
  to have the UIDs `prometheus`, `tempo` and `loki`. The `ops` repo has copies in
  `gitops/infra/observability/food-app`; copy every change there.
- Logs contain what the app writes. It must never log passwords, session IDs or invitation codes.
- Give every server its own `HOSTNAME`, or their metrics are mixed up.
- Give Grafana a contact point, such as email or a chat channel. Without one, alerts are only
  visible in Grafana itself.
- An alert that a server stopped needs a few minutes of history from before.
