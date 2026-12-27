# CPU limit: why a request gets slow when the CPU is short

Learned on 2026-12-27, in the load tests of [phase 0b](../lnp/phases/phase-0b-layers/README.md).

**In one sentence:** a CPU limit is a time budget that all threads share. When it is used up, every thread is paused, so requests hold their threads longer, the threads run out, and new requests queue.

## What 0.5 CPU means

It is not a slower CPU. It is an allowance for each 100 ms:

| `APP_CPUS` | CPU time per 100 ms, for all threads together |
|---|---|
| 0.5 | 50 ms, then **the whole app is paused** until the next 100 ms |
| 0.7 | 70 ms, then paused |
| 1 | 100 ms |
| 2 | 200 ms, by using two cores at the same time |

It is like a child who may watch TV for 30 minutes per hour. The TV is not slower. It goes off after 30 minutes, even in the middle of a show.

## Example: 10 threads

Ten threads need 8 ms of CPU each, so 80 ms in total. They start together and take turns.

With 0.5 CPU, on one core:

| Time | What happens |
|---|---|
| 0–48 ms | Threads 1 to 6 finish |
| 48–50 ms | Thread 7 gets 2 of its 8 ms |
| 50–100 ms | **All paused**: the 50 ms are used up |
| 100–106 ms | Thread 7 finishes |
| 106–130 ms | Threads 8 to 10 finish |

| `APP_CPUS` | The last thread finishes after |
|---|---|
| 0.5 | 130 ms |
| 1 | 80 ms |
| 2 | about 40 ms, because two threads run at once |

The work is 80 ms each time. More CPU only removes the waiting.

This is simplified. In reality the CPU switches between threads all the time, and several cores can use up the budget together: five threads at once need only 10 ms for it, and then all are paused for 90 ms.

Waiting for the database uses no CPU. That is why 10 threads can share one core well, as long as the budget is large enough.

## Two formulas

**Can the CPU keep up?** Highest rate = CPU time per second ÷ CPU time per request

**Are there enough threads?** Busy threads = requests per second × seconds that a request holds its thread (Little's law)

The lower of the two limits decides.

## Why the queue grows, or clears

Think of a shop with one worker. The requests are the customers, and the CPU is the worker's time.

0.5 CPU gives 50 ms in every 100 ms, so 500 ms of work per second. 0.7 CPU gives 700 ms. Say that 60 requests arrive per second and each needs 9 ms of CPU: 60 × 9 = **540 ms of new work per second**.

**With 0.5 CPU, 40 ms is left over every second.** It never gets done, because the next second brings another 540 ms:

| After | Work arrived | Work done | Left over | Requests waiting (left over ÷ 9 ms) |
|---|---|---|---|---|
| 1 s | 540 ms | 500 ms | 40 ms | about 4 |
| 2 s | 1080 ms | 1000 ms | 80 ms | about 9 |
| 5 s | 2700 ms | 2500 ms | 200 ms | about 22 |
| 10 s | 5400 ms | 5000 ms | 400 ms | about 44 |

A new request waits for all the work ahead of it. After 10 seconds that is 400 ms of work, at 500 ms per second: 0.8 seconds, before its own work starts.

**With 0.7 CPU, 160 ms is to spare every second.** If a burst leaves 400 ms of work waiting, the spare time clears it:

| After | Left over |
|---|---|
| Start | 400 ms |
| 1 s | 240 ms |
| 2 s | 80 ms |
| 3 s | 0 |

**The rule:** if more work arrives per second than the CPU can do, the queue grows. If less arrives, it clears.

In the test below, the queue did not grow all the time. In calmer periods a request needed only about 6 ms, and 60 × 6 = 360 ms fits into 500 ms. So the test was slow at the start, fine for much of the middle, and slow again at the end.

## What we measured

10 Tomcat threads, a pool of 5 connections, 0.5 CPU, 500 MB:

| target_rps | throughput | p50_ms | p99_ms | error_percent | app_cpu_percent | postgres_cpu_percent |
|---|---|---|---|---|---|---|
| 20 | 20.0 | 35 | 266 | 0 | 44 | 5 |
| 40 | 40.0 | 35 | 416 | 0 | 68 | 8 |
| 60 | 58.8 | 116 | **1548** | 0 | 84 | 10 |

60 failed because p99 was over the limit of 1000 ms. There were no errors.

Where the time went, per request on average:

| | 20 req/s | 60 req/s |
|---|---|---|
| Waiting for a thread | about 1 ms | **about 223 ms** |
| On a thread | 43 ms | 101 ms |
| ... of that, waiting for a connection | 2 ms | 29 ms |

**With the formulas:**

- CPU: a request needed about 7.3 ms of CPU, so 500 ÷ 7.3 = 68 req/s. In slow periods it needed about 9 ms, probably because Java was still compiling code. That gives 55 req/s, less than the 60 that arrived, so the queue grew.
- Threads: with enough CPU, 60 × 0.043 s = about 3 busy threads. In the slowest period, 60 × 0.154 s = about 9 of 10, so every burst had to queue.

**The CPU was the cause. The busy threads and the full pool were symptoms.**

## More CPU helps only until something else is full

An earlier run with the same threads and pool, but 2 CPUs and 1 GB, passed 200 req/s (p99 833 ms). At 250 it failed with only 38% CPU: throughput stopped at 238 req/s. Ten threads allow 10 ÷ 0.043 s = about 232 req/s, so now the threads were probably the limit.

| `APP_CPUS` | Ceiling, roughly | Limited by |
|---|---|---|
| 0.5 | 55 to 68 req/s | CPU |
| 2 | 230 req/s | Probably the threads |

So: **find what is full, increase only that, and test again. The limit moves to the next thing.**

## How to tell them apart

In Grafana, dashboard *JVM, Tomcat and pool*, when all threads are busy:

| App CPU | Limited by | Do |
|---|---|---|
| Near its limit | CPU | More CPU, or less work per request. More threads won't help |
| Low | The threads, or what they wait for | Look at *Waiting for a connection* and at PostgreSQL first, then add threads |

An average hides bursts: 84% over 45 seconds was already too much.

## What is not proven

- The pauses are concluded from CPU use and timing. Docker's own counter of them (`nr_throttled` in `cpu.stat`) was not read.
- The run with 2 CPUs also had more memory. To be sure, change only `APP_CPUS`.
- Runs near the limit differ: 60 req/s with 0.5 CPU gave a p99 between 557 and 3398 ms in four runs. Repeat a run before you trust it.

## References

- [Docker: resource constraints](https://docs.docker.com/engine/containers/resource_constraints/): `--cpus=0.5` equals a quota of 50 ms per period of 100 ms
- [Linux kernel: CFS bandwidth control](https://docs.kernel.org/scheduler/sched-bwc.html): threads are throttled when the quota is used up, until the next period
- [Kubernetes: resource management](https://kubernetes.io/docs/concepts/configuration/manage-resources-containers/): CPU limits work the same way there
- [Little's law](https://en.wikipedia.org/wiki/Little%27s_law): the formula for busy threads
- In this repository: [Tomcat](tomcat-server.md), [virtual threads](virtual-threads.md), [observability guide](observability-guide.md), [load tests](../lnp/README.md)
