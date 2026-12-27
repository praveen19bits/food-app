# ADR: baseline of one server

**Date:** 2026-12-27, for the run without a pool
**Computer:** Intel Core i5-12500H, 16 logical CPUs and 16 GB. Docker may use 6 CPUs and 9.7 GB. What else was running: *not noted*

## Measured

| Run | App CPU | Ceiling, req/s | p50 | p99 | Limited by |
|---|---|---|---|---|---|
| Baseline | 0.5 | | | | |
| Twice the CPU | 1 | | | | |
| No connection pool | 0.5 | Below 20, not found | 10,009 ms (timeout) | 10,050 ms (timeout) | CPU, most likely used up by opening database connections |

The run without a pool is `20261227-172510-phase-0-capacity-no-pool`. It had 10 Tomcat threads, and 1 CPU for PostgreSQL.

Slowest request of the journey:

## What I saw

*Which metric showed the limit first, and on which dashboard?*

### Without a connection pool

**All 900 requests timed out at 20 requests per second.** The app opened a new database connection for almost every query, so it finished only about 13 requests per second.

| During the test | Value | Meaning |
|---|---|---|
| New database connections | About 44 per second, 3 to 4 per request | **The likely cause** |
| App CPU | 95% of 0.5 CPU | Full |
| PostgreSQL CPU | 76% of 1 CPU | High. Running the queries took only about 0.04 to 0.07 s per second |
| `tomcat_threads_busy` | 10 of 10 | Full, because each request was slow |
| `food_app_requests_queued` | About 5,900 | Requests waiting for a thread |
| Open PostgreSQL connections | 5 to 7 of 100 | Not the limit |
| p50 and p99 inside the app | 0.66 s and 5.2 s | Without the time in the queue |

The queue showed it first: *Requests waiting for a thread*, on the dashboard "JVM, Tomcat and pool". [How Tomcat handles requests](../../../docs/tomcat-server.md) explains why so many could wait.

**What this run does not show:**

- **The exact ceiling.** The warm-up sent 150 requests per second, of which 97% failed. About 5,900 were still waiting when the test began, so its requests only joined the queue. But 13 finished per second is less than 20, so 20 would have been too much anyway.
- **Proof of the cause.** For that, only the pool may change: the same test with HikariCP is still to be done.

## Decision

*What to change next, and why.*

**Proposed, until the run with a pool confirms it:** use a connection pool, HikariCP, with 5 connections. It keeps connections open and reuses them, so the CPU goes to requests instead of logging in to the database.

Not more Tomcat threads: they were full only because each request was slow. Not a higher limit in PostgreSQL either: at most 7 of 100 connections were open.

Next: set `DB_POOL` to `com.zaxxer.hikari.HikariDataSource` in [phase.toml](phase.toml), then run `up` and `run capacity --label hikari`. Expected: almost no new connections, much less CPU for PostgreSQL, and a ceiling well above 20.

## Trade-off

*What it costs.*

- The pool's connections stay open, and use memory in PostgreSQL even when idle.
- The size has to be chosen. If it is too small, requests wait for a connection. If it is too large, PostgreSQL gets more work at once than its CPU can do.
- Every server has its own pool, and all of them share PostgreSQL's limit of 100.

## Explain it in two minutes

- What is the difference between latency and throughput?
- Why does p99 rise long before the average looks bad?
- Why is this one server a risk, even when it is fast enough?
