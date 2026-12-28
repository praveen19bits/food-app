# Phase 1: more servers

**Goal:** add a second server behind a load balancer, and find out whether twice the servers mean twice the requests.

One server with 1 CPU managed about 200 requests per second in phase 0b. Its CPU was the limit, and PostgreSQL's was below 30%. So a second server should help.

```mermaid
flowchart LR
    J["JMeter"] --> L["Load balancer<br/>nginx"]
    L --> A1["App 1<br/>1 CPU, pool of 10"]
    L --> A2["App 2<br/>1 CPU, pool of 10"]
    A1 --> D[("PostgreSQL<br/>and Redis")]
    A2 --> D
```

## Run it

**Guess the results first.** Then run each step:

```bash
python lnp/lnp.py up --phase phase-1-scale-out --step 1
python lnp/lnp.py seed --phase phase-1-scale-out
python lnp/lnp.py run capacity --phase phase-1-scale-out

python lnp/lnp.py up --phase phase-1-scale-out --step 2
python lnp/lnp.py run capacity --phase phase-1-scale-out

python lnp/lnp.py results
```

Step 1 is one server again, now behind the load balancer. Compare step 2 with that, and not with phase 0b: there, JMeter called the app directly.

For another number of servers, without a step: `up --set stack.APP_REPLICAS=3`. Mind the CPUs that Docker has: the servers, PostgreSQL, JMeter and Grafana share them.

## Where to look

| Where | What |
|---|---|
| `app_cpu_each` in the table | CPU of each server. Similar numbers mean that the load is spread evenly |
| `lb_cpu_percent` | Near 100, the load balancer is the limit |
| `postgres_cpu_percent` | It serves both servers now, so it should be about twice as high at twice the load |
| `jmeter_cpus` | Near `JMETER_CPUS`, the test measures JMeter |
| Grafana, *Servers running* | Should be 2 |
| Grafana, *JVM, Tomcat and pool* | Choose a server at the top, or see them all |

Which server answered a request is in the load balancer's log:

```bash
python lnp/lnp.py compose --phase phase-1-scale-out logs --tail 20 lb
```

## Stop one server

Run the journey, and in a second terminal stop a server in the middle of it:

```bash
docker stop food-app-lnp-app-2
docker start food-app-lnp-app-2
```

How many requests failed? What happened to the response times while one server did all the work? Users stay logged in, because sessions are in Redis.

## What to know

- **Connections add up.** Each server has its own pool: 2 servers x 10 = 20 of PostgreSQL's 100.
- **Each server caches vote counts itself**, for up to a second. Two requests in a row can therefore show slightly different counts. BR-16 allows 5 seconds.
- **The load balancer is now the single point of failure.** One nginx is enough to learn from, but not for production.

## Done when

- [ ] [ADR.md](ADR.md) has both ceilings, and what was full.
- [ ] You can explain why the second server did, or did not, double the ceiling.
- [ ] You can say what becomes the limit if you keep adding servers.
