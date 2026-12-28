# LNP: load and performance tests

Learn system design by breaking this app, one step at a time. Each phase finds a limit, explains it, adds **one** thing and measures again. Everything goes through the API; the website is not involved.

The full story of each phase is in the [roadmap](../docs/Lunch%20Roulette%20System%20Design%20Roadmap%20(0%20to%201M%20users).docx).

## What this is

A second copy of the app, made weak on purpose, and a robot that sends it requests. You raise the load until the app can't keep up, and find out why.

```mermaid
flowchart LR
    Y[You] -->|"python lnp/lnp.py run ..."| S[lnp.py]
    S -->|starts| J["JMeter<br/>the robot"]
    J -->|"login, vote, results"| B["Load balancer<br/>nginx"]
    B --> A["App<br/>only half a CPU"]
    A --> D[("PostgreSQL and Redis<br/>only test data")]
    A -->|numbers| G["Grafana<br/>shows why it is slow"]
    J -->|response times| R["lnp/results<br/>shows how slow it is"]
```

| Part | Why it is there |
|---|---|
| A separate copy of the app | Tests fill the database with thousands of fake votes. Your dev data must not be touched |
| Half a CPU | A strong app needs a huge load to break. A weak one breaks on a laptop, for the same reasons |
| JMeter | Pretends to be many users at once, and times every response |
| `phase.toml` | The settings of a phase in one file, so that you change numbers and not code |
| `lnp.py` | Runs the long Docker and JMeter commands for you, and prints a short table |

**Never opened this folder before?** Do only [phase 0](phases/phase-0/README.md), and ignore all other files.

## Start

You need Docker and Python 3.11 or later. JMeter runs in a container, in batch mode.

```bash
python lnp/lnp.py up                # start the app, with the limits of phase 0
python lnp/lnp.py seed              # fill the database
python lnp/lnp.py run journey       # 10 users, as in real life
python lnp/lnp.py run capacity      # more and more requests, until the app can't keep up
python lnp/lnp.py results           # all runs so far
python lnp/lnp.py down              # stop; the data stays
```

The tests have their own Docker project, `food-app-lnp`, with its own database and ports, so your dev data is safe. Both share the same CPUs, though. **Stop the dev stack while you measure**: `docker compose --profile full stop`.

| Address | What |
|---|---|
| <http://localhost:18080> | The API under test |
| <http://localhost:13000> | Grafana, with the dashboards of the [observability guide](../docs/observability-guide.md) |

## The phases

| Phase | Question | Status |
|---|---|---|
| [0](phases/phase-0/README.md) | How much can one small server do? | Ready |
| [0b](phases/phase-0b-layers/README.md) | Which layer inside it is the limit: threads, pool or database? | Draft: the steps still have to be tried out |
| [1](phases/phase-1-scale-out/README.md) | Do two servers behind a load balancer do twice as much? | Ready |
| 2 to 9 | As in the roadmap | Later |

The loop is the same in every phase:

1. **Baseline**: run the tests and note the numbers.
2. **Break it**: raise the load, or make something fail.
3. **Diagnose**: find the cause in Grafana, not by guessing.
4. **Fix**: change one thing.
5. **Measure again**: same test, and write before and after into the phase's `ADR.md`.
6. **Explain**: two minutes at a whiteboard. Why is this box here, and what does it cost?

### This app is already past the start

The roadmap begins with a naive app. This one already has several of the later fixes, so some of its problems won't appear by themselves:

| Phase | Already in the app | To see the problem anyway |
|---|---|---|
| 1 | Sessions are in Redis | Switch to sessions in memory, to see users logged out |
| 2 | Indexes on votes. Each server caches a round's counts for a second | Drop the index in the LNP database; switch the cache off |
| 4 | Photos are in object storage, with previews | Compare with a table that holds the files |
| 5 | Notifications are sent in the background, from a table | Compare with a real queue |
| 6 | One vote per member and round, and payments have an idempotency key | Drop the constraint in the LNP database |
| 7 | 10 votes at once, then one per second | Switch the limit off |

Each phase will add such a switch when we get there.

## The two tests

| | `journey` | `capacity` |
|---|---|---|
| Keeps constant | The number of users | The number of requests per second |
| A slow app gets | Fewer requests, because users wait for the response | Just as many, as from a crowd at noon |
| Answers | Is it fast for normal use? | How much can it take? |

`capacity` raises the rate step by step and stops at the first step that crosses a limit in `[limits]`. The step before it is the **ceiling**. In its table:

| Column | Meaning |
|---|---|
| `target_rps` | Requests sent per second |
| `throughput` | Successful responses per second, while the load was on. If it falls below the target, requests are piling up |
| `p50_ms`, `p95_ms`, `p99_ms` | 50, 95 and 99 of 100 requests were at least this fast |
| `app_cpu_percent`, `lb_cpu_percent`, `postgres_cpu_percent` | Share of the container's CPU limit. With several servers, the average of them |
| `app_cpu_each` | The same for each server, if there are several |
| `jmeter_cpus` | CPUs used by JMeter. Near its limit, `JMETER_CPUS`, the test measures JMeter and not the app |

An example, from phase 0 with half a CPU:

| target_rps | throughput | p50_ms | p99_ms | error_percent | app_cpu_percent |
|---|---|---|---|---|---|
| 60 | 60.0 | 8 | 167 | 0 | 70 |
| 90 | 90.0 | 9 | 451 | 0 | 85 |
| 120 | 116.1 | 1307 | 3008 | 1.22 | 104 |

At 90 requests per second all is well. At 120 the CPU is full, so requests wait in line and half of them take over a second. The ceiling is 90, and the CPU is the reason. [CPU limit](../docs/cpu-limit.md) explains why a short CPU makes requests wait.

Before each test the app gets extra CPU for a short **warm-up** that is not measured. Java is slow until it has compiled the code that runs often: without a proper warm-up, the same app already failed at 40.

Users of `capacity` log in before the test: checking a password is slow on purpose, and would hide everything else.

## Change the settings

All settings of a phase are in its `phase.toml`: container limits, amount of data, load and limits. To try a value once, without editing the file:

```bash
python lnp/lnp.py run capacity --set capacity.step_rps=50 --label bigger-steps
```

- `[stack]` is applied by `up`, so change it there: `python lnp/lnp.py up --set stack.APP_CPUS=2`.
- `stack.APP_REPLICAS` is the number of servers. Requests always pass the load balancer, even with one.
- `[data]` is applied by `seed`, which replaces all data.
- Add `--phase phase-0b-layers` to **every** command of another phase. Without it, phase 0 is used.

## Results

Each run gets a folder in `lnp/results`, which Git ignores: `summary.md`, `summary.json` with all settings, and JMeter's raw data as `.jtl`. A journey also has `report/index.html`.

Numbers from two laptops can't be compared, and two runs on the same one differ a little. Repeat a run before you trust a small difference.

## Problems

| You see | Do |
|---|---|
| The app is not ready after 5 minutes | `python lnp/lnp.py compose logs app` |
| `JMeter sent no requests` | Open the `.log` file it names |
| `needs … users with an open round` | `seed` again. Today's rounds close a week after seeding |
| You want to start over | `python lnp/lnp.py down --volumes`, then `up` and `seed` |

To look at a test plan, install [JMeter](https://jmeter.apache.org/download_jmeter.cgi) and open `lnp/jmeter/*.jmx`. Use its window for editing only, never for load.

## Files

| File | What |
|---|---|
| `lnp.py` | All commands |
| `phases/<phase>/phase.toml` | Settings of the phase |
| `phases/<phase>/README.md`, `ADR.md` | What to do, and what you found |
| `compose.yaml` | What differs from the dev stack |
| `seed.sql` | The test data |
| `jmeter/` | The test plans and JMeter's image |
| `toxiproxy/` | The proxy that slows down the database in phase 0b |
