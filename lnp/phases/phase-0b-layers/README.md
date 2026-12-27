# Phase 0b: which layer is the limit?

> **Draft.** Only steps 1 and 2 have been tried so far, so the rates in `phase.toml` may still change. Do [phase 0](../phase-0/README.md) first.

**Goal:** see that a request passes several queues, and that the narrowest one decides how much the server can do.

```mermaid
flowchart LR
    Q[Requests] --> T["1. Tomcat threads<br/>how many requests at once"]
    T --> C["2. Connection pool<br/>how many of them can use the database"]
    C --> P["3. PostgreSQL's limit<br/>connections of all servers together"]
```

A restaurant works the same way: waiters, a few passes to the kitchen, and the cooks. More waiters don't help when the kitchen is full.

Two settings differ from phase 0, so that the layers matter and not the app's CPU: the app has 2 CPUs, and each round trip to the database takes 5 ms, as over a network. A small proxy, Toxiproxy, adds that delay.

## The steps

Each step changes one layer. **Guess the result before you run it.**

| Step | Tomcat threads | Pool | PostgreSQL's limit | Question |
|---|---|---|---|---|
| 1 | **5** | none | 100 | What does a new connection for every query cost? |
| 2 | **50** | none | 100 | Do more threads help? |
| 3 | 50 | **2** | 100 | What does a pool change, even a tiny one? |
| 4 | 50 | **10** | 100 | Who is waiting now? |
| 5 | 50 | **30** | 100 | Is more always better? |
| 6 | 50 | 30 | **20** | What if the pool wants more than PostgreSQL allows? |
| 7 | **virtual** | 10 | 100 | Threads are nearly free now. What holds requests back? |
| 8 | virtual | **none** | 100 | What if nothing does? |

## Run a step

```bash
python lnp/lnp.py up --phase phase-0b-layers --step 1
python lnp/lnp.py run capacity --phase phase-0b-layers
```

Repeat with `--step 2` and so on, then compare with `python lnp/lnp.py results`. If you have not seeded in phase 0, run `python lnp/lnp.py seed --phase phase-0b-layers` after `up`.

Steps 1 and 2 are slow. If the first rate already fails, start lower: add `--set capacity.start_rps=5 --set capacity.step_rps=5` to `run`.

## Where to look

In Grafana, <http://localhost:13000>, dashboard *JVM, Tomcat and pool*:

| Panel | When this layer is the limit |
|---|---|
| *Request threads*, *Requests waiting for a thread* | All threads are busy, and requests wait |
| *Waiting for a connection* | Threads have work, but no connection. Empty in steps without a pool |
| *PostgreSQL connections* | Near PostgreSQL's limit |

Also look at `postgres_cpu_percent` in the table.

All threads busy does not always mean too few threads. If the app's CPU is near its limit, the CPU is the cause: see [CPU limit](../../../docs/cpu-limit.md), with an example from step 2.

## The first results

Step 1 failed at 50 requests per second: 65% of the requests timed out. PostgreSQL's CPU was full, while the app used only 29% of its own. The likely reason: every query opened a new connection, for which PostgreSQL has to start a process and check the password. A pool does that once and reuses the connection.

Step 2 was worse: with 50 threads, **every** request timed out, and PostgreSQL's CPU was just as full. More threads only sent more work to the layer that was already the limit.

## Done when

- [ ] [ADR.md](ADR.md) has a line for each step, with what was full.
- [ ] You can explain why a pool makes the app faster by allowing *fewer* connections.
- [ ] You can say what virtual threads improve, and what they don't.
