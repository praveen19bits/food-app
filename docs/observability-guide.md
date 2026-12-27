# Observability guide

How to see what Lunch Roulette is doing, and how to find out why it is slow or broken. The numbers in the examples come from real runs, mostly on a small test cluster with two servers.

- [Open the dashboards](#open-the-dashboards)
- [Three kinds of data](#three-kinds-of-data)
- [Which dashboard answers what](#which-dashboard-answers-what)
- [The numbers that matter](#the-numbers-that-matter)
- [Follow one slow request](#follow-one-slow-request)
- [Break it](#break-it)
- [From a symptom to a decision](#from-a-symptom-to-a-decision)
- [Good to know](#good-to-know)

## Open the dashboards

### In the cluster

Open <http://grafana.localtest.me> and log in as `admin`. This prints the password:

```powershell
kubectl -n observability get secret grafana-admin -o jsonpath='{.data.GF_SECURITY_ADMIN_PASSWORD}' | ForEach-Object { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($_)) }
```

If you changed the password in Grafana, the new one counts.

### On your machine

```powershell
docker compose --profile observability up -d
```

Start the app with `OTLP_ENABLED=true` in `.env`, then open <http://localhost:3000>. No login is needed. CPU and memory of the pods are missing here, because they come from Kubernetes.

To run the app in Docker too, with limits you can change, see [Run everything with Docker](run-with-docker.md).

### Find your way

Grafana starts on **Home**: eight numbers and the state of all alerts. Click a number to open the dashboard behind it. Every dashboard has the same links at the top, and they keep the time range. Point at the **i** next to a panel's title to read what it means.

## Three kinds of data

| | Answers | Example | Stored in |
|---|---|---|---|
| **Metrics** | *How much, how often?* Numbers over time, cheap to keep | "The p99 rose to 10 s at 12:03" | Prometheus |
| **Traces** | *Where did this one request spend its time?* | "30 s waiting, 0 s in the database" | Tempo |
| **Logs** | *What exactly happened?* | "Connection is not available, request timed out" | Loki |

Use them in that order. A metric tells you that something is wrong and since when, a trace shows where, and a log line says why. They are linked, so you never have to copy an ID.

```mermaid
flowchart LR
    A[food-app] -- metrics, traces, logs --> C[OpenTelemetry collector]
    C --> P[Prometheus]
    C --> T[Tempo]
    C --> L[Loki]
    P -- asks every 15 s --> E[Exporters of PostgreSQL and Redis]
    P -- asks every 15 s --> K[Kubernetes: CPU and memory of pods]
    G[Grafana] --> P & T & L
```

## Which dashboard answers what

| Dashboard | Open it to find out |
|---|---|
| **Home** | Is everything all right? |
| **Business** | Are people signing up, voting and paying? Do they hear the result in time? |
| **Food app** | Is the API fast and free of errors? Which route is slow, and is it the app, PostgreSQL or Redis? |
| **JVM, Tomcat and pool** | Are heap, garbage collection, request threads or database connections running out? |
| **PostgreSQL** | How many connections are left? Which query costs the most? Who waits for a lock? Is the pod short of CPU or memory? |
| **Redis** | Do the sessions still fit in memory? Are commands slow? |
| **Logs and traces** | What exactly happened in one request? |

Business metrics belong on a dashboard next to the technical ones because they catch what the others can't. If a change hides the vote button, latency and errors look perfect, but *Votes per minute* drops to zero.

## The numbers that matter

### Latency: look at the p99, not the average

Of 100 requests, 99 take 5 ms and one takes 5 s. The average is 55 ms, which describes none of them. The **p50** (5 ms) is what most users see, and the **p99** is what the unluckiest 1% see. With 25 requests a second, 1% is one unhappy user every 4 seconds.

- Only the p99 is high: something happens now and then, such as a lock, a GC pause or a full pool.
- The p50 is high too: every request is slow, for example because of a missing index or too little CPU.

### A request waits in two queues

```mermaid
flowchart LR
    R[Request] --> Q1[/waits for a thread/] --> T["Tomcat threads<br/>200 per server"]
    T --> Q2[/waits for a connection/] --> H["HikariCP pool<br/>10 per server"]
    H --> D["PostgreSQL<br/>100 connections for all servers"]
```

| | Tomcat threads | Connection pool (HikariCP) |
|---|---|---|
| Limits | Requests handled at the same time | Transactions at the same time |
| **Active / busy** | Threads handling a request | Connections running a transaction |
| **Idle** | Ready for the next request | Ready for the next transaction |
| **Waiting** | *Requests waiting for a thread* | *Waiting threads* |
| If the queue doesn't move | The user waits, with no error from the app | The request fails with status 500 after 30 seconds |

**Waiting is the number to watch.** "10 of 10 active" may be a well-used pool. "10 of 10 active and 20 waiting" is a bottleneck.

The first queue is easy to miss. *Processing time* starts when a thread takes the request, so the wait before that is missing. In a test with only 5 threads and 20 requests that got stuck, the dashboard showed 5 busy threads and **15 waiting**. All 20 users waited 38 seconds, but for the 15 the app had measured only the last part.

*Total time*, next to it on **Food app**, includes the wait:

| Panel | Measures | Compare it with |
|---|---|---|
| *Processing time* | The app's own work, including its queries | The trace of a request |
| *Total time* | The wait for a thread plus the processing | What users see, and the response times of JMeter |

If the two are equal, nobody waits for a thread. If only *Total time* rises, requests are queueing.

*Total time* still comes out a little below JMeter, which also measures the network and the connection. The graph shows about the last minute, while the load test's table covers a whole step, so a short burst can differ too.

### How large should the pool be?

> connections in use = transactions per second × seconds each one holds a connection

A pool of 10 whose transactions take 20 ms can do 10 ÷ 0.02 = **500 a second**. If a slow query makes them take 200 ms, only 50 are left. *Holding a connection* shows the time.

So a full pool usually calls for shorter transactions, not for a larger pool. A larger pool moves the queue into PostgreSQL, which works on only about as many queries at a time as it has CPUs.

Before you add servers, multiply. PostgreSQL allows 100 connections, and each server may take 10:

| Servers | Connections | |
|---|---|---|
| 2 | 20 | Today |
| 8 | 80 | The alert is close |
| 10 | 100 | Nothing left for the exporter or an administrator |

PostgreSQL normally keeps 3 connections back for superusers. That doesn't help here, because the app logs in as a superuser itself. Beyond this point, a shared pool such as PgBouncer is needed.

### JVM memory

- **Heap** should look like a saw: it fills up, and garbage collection (GC) empties it. Look at *Heap still full after GC*. If that keeps rising for hours, there is a memory leak.
- **Pod memory** is more than the heap: it includes classes, threads and buffers. Kubernetes looks at the pod, not at the heap. In the test, the heap used about 100 MB while the pod used 600 MB.
- **Out of memory** comes in two kinds. If the *heap* is full, the log says `OutOfMemoryError`. If the *pod* is over its limit, Kubernetes kills it without a word in the log; look at *Pod restarts* on Food app.
- **GC pauses** stop all requests of a server, so they show up in the p99.

### PostgreSQL

| Panel | Healthy | If not |
|---|---|---|
| *PostgreSQL connections* | Mostly idle, well below 100 | Many **active**: slow queries or locks. Many **idle in transaction**: the app holds a transaction while doing something else |
| *What active connections wait for* | Empty | **Lock**: another transaction is in the way. **IO**: the disk |
| *Read from memory* | Above 99% | More memory, or an index |
| *Rows read and rows needed* | Close together | PostgreSQL reads far more than it needs: an index is missing |
| *Most expensive app queries* | | Start at the top. It sorts by total time, so a 2 ms query that runs 1,000 times a second is above a 1 s query that runs once a minute |
| *How busy each app query keeps the database* | A few percent | Calls per second × average time. 100% is one connection that runs only this query. If it rises, compare *Calls* and *Average* in the table: more calls means more traffic, a higher average means the query got slower |

Queries that the app does not send, such as the ones that collect these numbers, are in their own table, *Other queries*.

*What it does* and *When it runs* come from a list in `postgres.json`, which recognizes a query by how it starts. For a new query, add it to the value mappings of both columns and to the graph's *Rename fields by regex*. Until then the table says "(no description yet)" and the graph shows the SQL.

### Redis

Redis holds the login sessions. It has 128 MB, and is set to refuse writes rather than drop sessions when full. **Evicted** must therefore stay at 0, and *Refused writes* too. Redis runs one command at a time, so 1 CPU is its limit.

## Follow one slow request

1. On **Food app**, look at *Processing time*. The dots are single requests. Click one that is high up, then *View trace*.
2. The trace shows every step as a bar. This is a normal vote, 5.8 ms in all:

   ```text
   http put /api/rounds/{roundId}/vote          5.8 ms
     hgetall       (Redis: load the session)    0.2 ms
     evalsha       (Redis: rate limit)          0.2 ms
     query         SELECT ... the member        0.3 ms
     query         SELECT ... the restaurant    0.1 ms
     query         SELECT ... is it open?       0.2 ms
     query         INSERT INTO vote ...         0.2 ms
     exists, hmset, pexpireat (Redis: session)  0.6 ms
   ```

   Look for one long bar (a slow query), many equal bars (an N+1 problem: one query per item of a list), or a **gap** without bars (the app is computing, or waiting).
3. Click the log symbol next to a step to see the log lines of this request.

It works the other way round too: on **Logs and traces**, open a log line and click *Trace*. If a user reports a problem, ask for the `X-Trace-Id` header of the response, and search for it in *Explore* → *Tempo*.

## Break it

Try these in the cluster, never on a system that others use. Before each one, write down what you expect. Metrics arrive every 15 seconds.

### 1. One lock stops the whole app

This locks the table of users for 45 seconds, as a careless migration would:

```powershell
kubectl -n food-app exec deploy/food-app-postgres -- psql -U foodapp -d foodapp -c "BEGIN" -c "LOCK TABLE app_user" -c "SELECT pg_sleep(45)" -c "COMMIT"
```

Immediately run this in a second terminal. It sends 60 logins at once:

```powershell
'{"email":"nobody@example.com","password":"Password123"}' | Set-Content -Encoding ascii $env:TEMP\login.json
curl.exe -s -Z --parallel-immediate --parallel-max 60 -H "Content-Type: application/json" -d "@$env:TEMP\login.json" -o NUL -w "%{http_code}\n" "http://food-app.localtest.me/api/auth/login?n=[1-60]" | Group-Object -NoElement
```

What happened in the test, with two servers:

| Where | What it showed |
|---|---|
| Terminal | **40 × status 500** after about 30 s, and 20 × 401 (the correct answer, as this user doesn't exist) after 44 s |
| JVM, Tomcat and pool | 20 of 20 connections active, **47 threads waiting**, 60 Tomcat threads busy, 0 requests waiting for a thread |
| PostgreSQL | 20 active connections, all waiting for **Lock**. The CPU was almost idle: 0.04 |
| Alerts | "Requests wait for a database connection" fired |
| Trace of a failed login | 30 s, and not a single query |
| Its log | `Connection is not available, request timed out after 30000ms (total=10, active=10, idle=0, waiting=4)` |

What to learn from it:

- **40 failed because 20 connections were taken.** The 40 never reached the database. The other 7 waiting threads were background jobs: the lock hurt parts of the app that have nothing to do with logins.
- **A full pool doesn't mean a busy database.** With the CPU at 0.04, a bigger database would have changed nothing.
- **For 30 seconds, no request seemed to fail**, because a request is measured when it ends. *Waiting threads* rose at once. Queues warn earlier than errors.

Run it again, and while it is stuck, ask PostgreSQL who blocks whom:

```powershell
kubectl -n food-app exec deploy/food-app-postgres -- psql -U foodapp -d foodapp -c "SELECT pid, wait_event_type, state, left(query, 60) AS query, pg_blocking_pids(pid) AS blocked_by FROM pg_stat_activity WHERE datname = 'foodapp'"
```

### 2. Redis is full

```powershell
kubectl -n food-app exec deploy/food-app-redis-sessions -- redis-cli CONFIG SET maxmemory 1mb
```

Now try to log in or sign up. Then put it back; restarting the pod does the same:

```powershell
kubectl -n food-app exec deploy/food-app-redis-sessions -- redis-cli CONFIG SET maxmemory 128mb
```

In the test, sign-ups failed with status 500. The **Redis** dashboard showed memory above 100% and hundreds of *Refused writes*, and the log said `OOM command not allowed when used memory > 'maxmemory'`. PostgreSQL was fine all the time. Everybody needs a session, so Redis is as critical as the database.

### 3. Too few request threads

This one runs on your machine. Stop the app, set the environment variable `SERVER_TOMCAT_THREADS_MAX=5` (it has no effect in `.env`), and start it again. Then lock the table and send 20 logins, as in the first experiment but with your local container and `http://localhost:8080`:

```powershell
docker compose exec postgres psql -U user -d food_app -c "BEGIN" -c "LOCK TABLE app_user" -c "SELECT pg_sleep(45)" -c "COMMIT"
```

*Request threads* shows 5 busy, and *Requests waiting for a thread* shows 15. The pool has connections to spare: this time the first queue is the bottleneck. No request fails, because the five in the pool never wait for a connection. The rest just wait.

### More ideas

| Break | Watch |
|---|---|
| Delete a pod: `kubectl -n food-app delete pod <name>` | *Servers sending metrics*. Do requests fail in the meantime? |
| Send more and more requests with [k6](https://k6.io) | What runs out first: CPU, threads or the pool? |
| Drop an index in a test database | *Rows read by scanning whole tables*, *Most expensive app queries* |

## From a symptom to a decision

| You see | Look at | Then consider |
|---|---|---|
| p99 high, threads waiting for a connection, database CPU **low** | *What active connections wait for*, *Holding a connection* | Shorter transactions, fewer locks |
| p99 high, database CPU **at its limit** | *Most expensive app queries* | An index first, then a cache, read replicas or a larger machine |
| CPU of the app at its limit, database calm | *CPU*, *Pod: CPU* | More servers. Check the connections first |
| *Requests waiting for a thread* above 0 | What the busy threads wait for | Fix that. More threads help only if they wait for something with room to spare |
| Connections close to `max_connections` | Servers × pool size | Smaller pools or PgBouncer |
| *Waiting notifications* keeps growing | *Time until members are notified* | More workers, or a message queue |
| Redis memory rising steadily | *Keys* | Shorter sessions, more memory |

Measure before and after every change. If the number that made you change something didn't move, undo the change.

## Good to know

- **Alerts** are on Home and under *Alerting*. They reach nobody until you add a contact point, such as email.
- **Times have a ceiling on the graph.** *Processing time* shows requests longer than 10 seconds as 10 seconds, and *Total time* those longer than 30 seconds as 30. The trace has the real processing time.
- **"Since the beginning" on Business is an estimate** by PostgreSQL. It is cheap, and a little behind. The numbers for the time range are counted by the app and exact, except for the last seconds before a server crashes.
- **During a lock, sizes and row counts of tables can be missing** on the PostgreSQL dashboard. The exporter gives up on them after half a second, so that the rest still arrives.
- **Every server needs its own name** (`HOSTNAME`). Two with the same name overwrite each other's numbers. In Kubernetes it is the name of the pod.
- **How long data is kept in the cluster:** metrics and logs 7 days, traces 3 days.
- **Change a dashboard** in `observability/dashboards`, because Grafana can't save changes to these. Then copy it to the `ops` repo; see [observability/README.md](../observability/README.md).
