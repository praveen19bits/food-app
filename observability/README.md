# Observability

The app measures itself with Micrometer and sends metrics and traces over OTLP. This folder holds
what an operator needs on the other side: a dashboard and alerts for Grafana.

| File | Contents |
|------|----------|
| `dashboards/food-app.json` | Latency, traffic, errors and saturation, per route and per server (UC-045) |
| `alerts.yaml` | Alerts on errors, latency, slow votes, failed notifications and stopped servers (UC-046) |
| `dashboards.yaml` | Tells Grafana where the dashboard is |

## Try it locally

Start Grafana, with Prometheus for metrics and Tempo for traces, next to the other containers:

```bash
docker compose --profile observability up -d
```

Then start the app with `OTLP_ENABLED=true`, for example from `.env`. The dashboard is at
<http://localhost:3000/d/food-app>, and the alerts are under *Alerting*. Metrics arrive every 15
seconds.

## Follow one request

Every response has the header `X-Trace-Id`, and every log line of that request contains the same
ID. In Grafana, open *Explore*, choose *Tempo* and enter the ID. The trace shows how long each
query to PostgreSQL, each Redis command and the app itself took. A service that calls the app with
a `traceparent` header finds its own part in the same trace.

Background jobs and health checks are not traced; see `ObservationConfig`.

## In production

| Variable | Meaning |
|----------|---------|
| `OTLP_ENABLED` | `true` sends metrics and traces |
| `OTLP_ENDPOINT` | Address of an OpenTelemetry collector, without `/v1/...` |
| `TRACING_SAMPLING` | Share of requests to trace, from 0 to 1. The default 1 traces all of them |

- Import the dashboard and the alerts into the Grafana that receives the data. Both expect its
  Prometheus data source to have the UID `prometheus`.
- Give Grafana a contact point, such as email or a chat channel. Without one, alerts are only
  visible in Grafana itself.
- An alert that a server stopped needs a few minutes of history from before.
