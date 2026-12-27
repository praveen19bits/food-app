# Virtual threads compared with Tomcat's threads

What changes when Tomcat uses virtual threads, and when they help. Read [How Tomcat handles requests](tomcat-server.md) first.

It applies to Java 21, Spring Boot 4.2.1 and Tomcat 11.0.30, the versions of this app. It was checked against the [official references](#official-references).

## In short

- A virtual thread is a very cheap thread. Every request gets **its own**, at once.
- It uses a real thread, the **carrier**, only while it runs code. While it waits, the carrier runs another virtual thread.
- That makes **waiting** cheap. It doesn't make code faster, and it adds no CPU.
- Nothing limits the number of running requests any more, so **something else has to protect the database**. That is the connection pool.

## Three words

| Word | Meaning | In a restaurant |
|---|---|---|
| Normal thread, or platform thread | A thread of the operating system. Expensive, so Tomcat keeps a limited number | A waiter who stands at the table until the kitchen is done |
| Virtual thread | A thread that Java manages. Cheap, one for each request | The order slip of one table |
| Carrier | The normal thread that a virtual thread runs on | A waiter who works on one slip, and takes the next while the kitchen cooks |

## What changes in Tomcat

| Step | Normal threads | Virtual threads |
|---|---|---|
| Accept the connection | Acceptor, 1 thread | The same |
| Watch the sockets | Poller, 1 thread | The same |
| Wait for a thread | Task queue, if all are busy | **No queue**, a new virtual thread starts at once |
| Run your code and send the response | One of `exec-1` to `exec-N`, reused | `tomcat-handler-N`, ends when the work is done |
| Limit on running requests | `threads.max` | **None**, `threads.max` has no effect |
| Limit on open connections | `max-connections` | The same |

```
Normal:   Poller → task queue → one of 10 exec threads → your code
Virtual:  Poller → a new virtual thread for each request → your code
                       runs on a carrier, and leaves it while waiting
```

## How many carriers are there?

As many as the CPUs that Java sees. Java sees only whole CPUs, so it rounds up:

| CPU limit of the container | Java sees | Carriers | They can run |
|---|---|---|---|
| **0.5** | 1 | **1** | **Half of the time** |
| 1 | 1 | 1 | All the time |
| 2 | 2 | 2 | All the time |

So **0.5 CPU does not mean half a carrier**. There is one, but the operating system pauses the whole container when it has used up its share, usually 50 ms of every 100 ms.

Java reads the number of CPUs once, when it prepares the carriers. More CPU later, as in the warm-up of the load test, does not add any. In special cases, Java adds carriers for a while.

## Example: Asha and Ravi, one carrier

Each request needs 10 ms of CPU, and then waits 200 ms for a slow service.

| Time | What happens | The carrier |
|---|---|---|
| 0 ms | Asha's request arrives, and gets virtual thread 1 | Runs 1 |
| 10 ms | 1 calls the service, and **leaves the carrier** | Free |
| 11 ms | Ravi's request arrives, and gets virtual thread 2 | Runs 2 |
| 21 ms | 2 calls the service, and leaves the carrier | Free |
| 210 ms | Asha's answer is there. 1 returns to the carrier and responds | Runs 1 |
| 221 ms | Ravi's answer is there. 2 responds | Runs 2 |

**With one normal thread**, that thread would wait for Asha's service and do nothing else. Ravi's request would start only at 210 ms, and be done at about 420 ms.

## Measured: does it help?

200 tasks at once, each with about 10 ms of CPU and 200 ms of waiting. This was a small test program with the Java of the app's image, not the app itself. Three rounds each, on 27 December 2026:

| CPU limit | 10 normal threads | Virtual threads | What limits the virtual threads |
|---|---|---|---|
| 1 | 4.3 to 4.4 s | **1.8 to 1.9 s** | The CPU |
| 0.5 | 4.6 to 5.3 s | 3.5 to 4.5 s | The CPU, twice as early |

- **With 1 CPU**, the normal threads mostly stood around waiting, and the CPU was more than half idle. Virtual threads used that idle time.
- **With 0.5 CPU**, most of the gain is gone. There is hardly any idle CPU to use.

If the work is only CPU and no waiting, more threads don't help, whether virtual or not. The Java documentation says so too.

## When do they help?

| A request mostly | Do virtual threads help? |
|---|---|
| Waits for something with room to spare, such as another service | **Yes** |
| Calculates, such as checking a password | No, the CPU is the limit |
| Waits for something that is already full, such as PostgreSQL | No, more requests only push harder |

## Would they have fixed the load test without a pool?

**Probably not.** There, the CPU was full from opening about 44 database connections per second. Virtual threads open just as many for each request.

| | 10 normal threads, no pool | Virtual threads, no pool |
|---|---|---|
| Requests that run at once | 10 | All that have arrived |
| Database connections wanted at once | About 10 | One for each running request |
| PostgreSQL's limit of 100 | Never reached | Probably reached: `too many clients already` |

The 10 threads were slow, but they also protected the database. This is an expectation, not a measurement. Steps 7 and 8 of [phase 0b](../lnp/phases/phase-0b-layers/README.md) test it.

### What limits the database then?

| Setup | Limit |
|---|---|
| Normal threads, no pool | The number of threads |
| Virtual threads, no pool | Nothing, until PostgreSQL refuses |
| **Virtual threads, pool of 10** | **The pool.** The other requests wait for a connection |

Don't put virtual threads in a pool to limit them. Limit the scarce thing itself: a connection pool, or a `Semaphore`, as `RestaurantService` does for restaurant details.

## Watch out on Java 21: pinning

While a virtual thread waits **inside a `synchronized` block**, it usually can't leave its carrier. That is called *pinning*. With 0.5 or 1 CPU there is only one carrier, so one pinned thread can hold up all other requests.

Java 24 fixed nearly all such cases. Spring Boot therefore strongly recommends Java 24 or later for virtual threads. This app uses 21.

## Turn them on

In the app:

```properties
spring.threads.virtual.enabled=true
```

In the load test, set `VIRTUAL_THREADS = true` under `[stack]` in `phase.toml`, then run `up` again.

**Grafana then shows less.** Tomcat can't count its virtual threads, so `tomcat_threads_busy` is -1, and `food_app_requests_queued` has no value. Look instead at *Waiting for a connection* and *PostgreSQL connections*, because that is where requests wait now.

## Side by side

| | Normal Tomcat threads | Virtual threads |
|---|---|---|
| How many | `threads.max`, 200 by default | One for each running request |
| While waiting for the database | Blocked, does nothing else | Leaves the carrier to others |
| Where requests wait under load | Tomcat's task queue | Inside your code, such as for the pool |
| Protects the database | Yes, a little, by the number of threads | No, you need a pool |
| Makes code faster | No | No |
| Good for | Any work, with a fixed limit | Many requests that mostly wait |

## Official references

| What | Where |
|---|---|
| What virtual threads are for, "scale, not speed", and why not to pool them | [JEP 444: Virtual Threads](https://openjdk.org/jeps/444) |
| Carriers and pinning in Java 21 | [Oracle's guide to virtual threads](https://docs.oracle.com/en/java/javase/21/core/virtual-threads.html) |
| The fix for pinning in Java 24 | [JEP 491](https://openjdk.org/jeps/491) |
| Turning them on, and the recommended Java version | [Spring Boot, Virtual threads](https://docs.spring.io/spring-boot/reference/features/spring-application.html#features.spring-application.virtual-threads) |
| Tomcat starts one for each task | [VirtualThreadExecutor](https://github.com/apache/tomcat/blob/11.0.30/java/org/apache/tomcat/util/threads/VirtualThreadExecutor.java), `execute()` |
| The number of carriers | [VirtualThread](https://github.com/openjdk/jdk21u/blob/jdk-21.0.4-ga/src/java.base/share/classes/java/lang/VirtualThread.java) of Java 21, `createDefaultScheduler()` |
