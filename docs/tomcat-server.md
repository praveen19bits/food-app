# How Tomcat handles requests

What happens between a client connecting and getting its answer, and why requests wait.

It applies to **Tomcat 11.0.30**, which Spring Boot 4.2.1 brings along, with its default NIO connector and without virtual threads. What those change is in [Virtual threads compared with Tomcat's threads](virtual-threads.md). It was checked against the [official documentation and source code](#official-references).

## In short

- A **connection** is an open socket. It is not a thread.
- **One thread accepts** connections, **one thread watches** them, and **a pool of threads runs your code**.
- When all threads of the pool are busy, requests wait in a queue. By default, that queue has practically no limit.
- Tomcat has **no timeout** for waiting in the queue, or for running your code.
- The thread that runs your code also sends the response.

## Socket or thread?

Most of the confusion about Tomcat comes from mixing up these two. **A socket is a connection, a thread is a worker.**

| | Socket | Thread |
|---|---|---|
| What it is | An open line to one client | Something that runs code |
| Does it work? | No, it stays open and carries data | Yes, it reads the request, runs your code and sends the response |
| Limited by | `max-connections` | `threads.max` |
| Cost when idle | A little memory | More memory, and one worker fewer for others |
| In the [example below](#a-real-example-10-threads-and-5900-connections) | About 5,900 | 10 exec threads, 1 Acceptor and 1 Poller |

In a restaurant, sockets are the **tables with customers**, and threads are the **waiters**. A table serves nobody, and a waiter doesn't stay at one table.

Older servers gave every connection its own thread, so 5,900 connections needed 5,900 threads. Here, a socket gets an exec thread only while a request is being handled.

For every setting and metric, ask: does it count tables or waiters?

| Metric | Counts |
|---|---|
| `tomcat_connections_current` | Tables with customers |
| `tomcat_threads_busy` | Waiters who are serving somebody |
| `food_app_requests_queued` | Tables that have called, and wait for a waiter |

## The three kinds of threads

| Thread | How many | Job |
|---|---|---|
| `http-nio-8080-Acceptor` | 1 | Accepts new connections |
| `http-nio-8080-Poller` | 1 | Watches the open connections, and queues those that have sent something |
| `http-nio-8080-exec-1`, `-2`, ... | Up to `threads.max` | Reads the request, runs the controller, service and queries, sends the response |

In the app's log, `[nio-8080-exec-7]` is the shortened name of `http-nio-8080-exec-7`.

## The path of a request

```
Client
  │ connects
  ▼
Acceptor         counts the connection (limit: max-connections), accepts it
  │ registers the socket
  ▼
Poller           "which of these sockets have data to read?"
  │ hands over a task: "handle socket 7"
  ▼
Task queue       waits here while all exec threads are busy
  │ the next free exec thread takes the oldest task
  ▼
exec-3           reads the request from socket 7
                 runs your code
                 writes the response to socket 7  ──►  Client
  │ if the connection stays open
  ▼
Poller           watches socket 7 again
```

The Poller doesn't choose an exec thread. It only adds a task, and a free thread takes it.

If there are fewer than `threads.max` threads and none is free, Tomcat starts a new one before it queues anything.

### Does the connection move between threads?

No. The **work** moves from the Poller to an exec thread. The **socket** stays the same object, and the task only points to it. That is how exec-3 knows where to send the response.

It is like a company's phone. Asha's call is on line 7. The first person answers it and writes "line 7" on a slip. A free colleague takes the slip, picks up line 7, and answers her directly. Asha stayed on line 7 the whole time.

### Why is there a Poller?

It finds the few sockets that need work among thousands that don't. Suppose 1,000 users are connected, and 5 of them send a request right now:

| | Threads needed |
|---|---|
| Without a Poller, one thread waits for each user | 1,000, of which 995 only wait |
| With a Poller | 1 Poller and 5 exec threads |

## Example: two users, one exec thread

Asha and Ravi keep their connections open and ask for the results now and then. To keep it simple, there is only one exec thread.

| Time | What happens | Asha's connection | Ravi's connection | exec-1 |
|---|---|---|---|---|
| 0.0 s | Both connect and send nothing | Watched by the Poller | Watched by the Poller | Free |
| 1.0 s | Asha sends a request | Being handled | Watched by the Poller | Works for Asha |
| 1.1 s | Ravi sends a request | Being handled | **In the queue** | Works for Asha |
| 1.3 s | Asha gets her response | Watched by the Poller, still open | Being handled | Works for Ravi |
| 1.6 s | Ravi gets his response | Watched by the Poller | Watched by the Poller, still open | Free |
| 4.0 s | Asha sends another request, on the same connection | Being handled | Watched by the Poller | Works for Asha |

An exec thread belongs to a connection only **while it handles one request**. So a few threads can serve many connections.

## When does a connection close?

Not after it is accepted, and usually not after the response either. HTTP/1.1 keeps it open for the next request, which is called *keep-alive*. It closes when

- the client closes it, or asks for it with `Connection: close`
- the client sends no other request within `keep-alive-timeout`
- it has served `max-keep-alive-requests` requests
- there is a network or protocol error

`max-connections` is the limit of a **counter**: plus 1 when a connection is accepted, minus 1 when it closes.

## The settings

All of them start with `server.tomcat.`. There are more, for example for access logs and uploads. These matter under load:

| Setting | Default | Meaning |
|---|---|---|
| `threads.max` | 200 | Requests handled at the same time |
| `threads.min-spare` | 10 | Threads that are always kept, even if idle |
| `threads.max-queue-capacity` | 2,147,483,647 | Tasks that can wait for a thread. A task that no longer fits is rejected, and its connection is closed |
| `max-connections` | 8,192 | Open connections, including idle and waiting ones |
| `accept-count` | 100 | Connections that the operating system holds when `max-connections` is reached. It may use another number |
| `connection-timeout` | 60 s | How long Tomcat waits for the client to **send** its request |
| `keep-alive-timeout` | Same as `connection-timeout` | How long an idle connection stays open |
| `max-keep-alive-requests` | 100 | Requests per connection before Tomcat closes it |

This app sets only `threads.max`, with `APP_TOMCAT_THREADS` in [compose.yaml](../compose.yaml): 200 by default, and 10 in the [load test](../lnp/phases/phase-0/phase.toml).

### Which timeout stops slow code?

None of Tomcat's, for ordinary requests like ours:

| Stage | Limit | Timeout |
|---|---|---|
| Waiting for the client to send the request | `max-connections` | `connection-timeout` |
| Waiting for an exec thread | `threads.max-queue-capacity` | **None** |
| Running your code | `threads.max` | **None** |

A client can give up earlier, but the server doesn't notice at once. So put timeouts on what your code waits for. This app, for example, waits at most 2 seconds for Redis, and stops a query for restaurant details after 1 second.

## How many threads do you need?

```
busy threads = requests per second × seconds per request
```

For 100 requests per second:

| One request takes | Busy threads | With 10 threads |
|---|---|---|
| 0.05 s | 5 | Fine |
| 0.6 s | 60 | The queue grows without end |

More threads help only if there is CPU, and a database, to do the extra work. Otherwise it is better to make each request faster.

## A real example: 10 threads and 5,900 connections

From the load test `phase-0-capacity-no-pool` on 27 December 2026, with 10 exec threads, half a CPU, and **no database connection pool**.

1. The warm-up sent 150 requests per second for 45 seconds, about 6,750. Each opened its own connection.
2. The app finished only about 15 per second, so roughly 5,900 were left waiting.
3. Then the test sent 20 per second. All 900 waited behind them, and JMeter gave up on each after 10 seconds.

| Grafana, during the test | Value | Limit |
|---|---|---|
| `tomcat_threads_busy` | 10 | 10, **full** |
| `tomcat_connections_current` | about 5,900 to 6,000 | 8,192 |
| `food_app_requests_queued`, the task queue | about 5,800 to 6,000 | Practically none |
| Finished requests | about 13 per second | |

Nearly every open connection was a request waiting in the task queue. At 17:26:15, for example, there were 5,955 connections and 5,944 waiting tasks. Nearly all of the difference is the 10 being handled.

**Why did Tomcat accept so many?** Accepting is quick and doesn't wait for the exec threads. Only `max-connections` stops it.

**Why did the connections stay after JMeter had given up?** The Poller stops watching a socket when it queues its task. So nobody notices that the client has left, until an exec thread gets to it. The thread then usually does all the work, for a response that nobody reads.

### And the database?

A waiting request has not run any code yet, so it has no database connection. Only the 10 busy threads can open one, and without a pool each opened several **one after another**:

| | Per request | For 10 running requests |
|---|---|---|
| Opened in total | About 3 to 4 | About 40 |
| Open at the same moment | At most about 1 | **At most about 10** |

PostgreSQL's limit is 100. Grafana showed only 5 to 9 connections during the warm-up and the test, including those of the monitoring. The problem was not their number, but opening about 44 new ones per second. A pool such as HikariCP keeps them open and reuses them.

## Should you change the limits?

A shorter queue makes an overloaded server recover sooner, because it does less work for clients that have left:

```properties
server.tomcat.max-connections=200
server.tomcat.accept-count=50
```

This is an example, not a recommendation for this app. Idle keep-alive connections count too, so a value that is too low locks out real users. It also doesn't make the app faster: clients above the limit are refused, or time out while connecting.

## Where to look in Grafana

The dashboard "JVM, Tomcat and pool"; see the [observability guide](observability-guide.md).

| Panel | Question |
|---|---|
| *Tomcat threads in use* | Are all exec threads busy? |
| *Requests waiting for a thread* | Is there a queue? |
| *Open connections* | How close is it to `max-connections`? |

The app's own response times start when an exec thread takes the request. **They don't include the time in the queue.** In the example, the app measured a p50 of 0.66 seconds, while every client waited 10 seconds and got nothing.

## Official references

| What | Where |
|---|---|
| One thread per request, and what happens when all are busy | [HTTP Connector, Introduction](https://tomcat.apache.org/tomcat-11.0-doc/config/http.html#Introduction) |
| All settings, under Tomcat's own names | [HTTP Connector, Attributes](https://tomcat.apache.org/tomcat-11.0-doc/config/http.html#Attributes) |
| Waiting for the next request blocks no thread, but writing the response does | [HTTP Connector, Connector Comparison](https://tomcat.apache.org/tomcat-11.0-doc/config/http.html#Connector_Comparison) |
| The settings in Spring Boot | [Common Application Properties](https://docs.spring.io/spring-boot/appendix/application-properties/index.html), search for `server.tomcat` |

The documentation hardly describes the Acceptor, the Poller and the task queue. For those, see the source code of 11.0.30:

| Class | Look at |
|---|---|
| [Acceptor](https://github.com/apache/tomcat/blob/11.0.30/java/org/apache/tomcat/util/net/Acceptor.java) | `run()`: counts, accepts, and hands the socket over |
| [NioEndpoint](https://github.com/apache/tomcat/blob/11.0.30/java/org/apache/tomcat/util/net/NioEndpoint.java) | `Poller.run()` and `processKey()`: stops watching the socket and creates the task |
| [AbstractEndpoint](https://github.com/apache/tomcat/blob/11.0.30/java/org/apache/tomcat/util/net/AbstractEndpoint.java) | `processSocket()`: gives the task to the thread pool |
| [TaskQueue](https://github.com/apache/tomcat/blob/11.0.30/java/org/apache/tomcat/util/threads/TaskQueue.java) | `offer()`: queue the task, or start a new thread |

Two details where the documentation is more exact, or uses other words:

- It says that connections are "queued inside the server socket" until a thread is free. In the source code, a request that has arrived waits as a task in the thread pool's queue.
- When `max-connections` is reached, Tomcat may accept one more connection, but doesn't process it until another closes.
