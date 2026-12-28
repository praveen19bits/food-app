# Run everything with Docker

Starts the whole application: website, load balancer, two app containers, PostgreSQL, Redis, photo storage and Grafana. You need Docker, and the `food-app-frontend` repo next to this one. Java and Node are not needed.

```bash
docker compose --profile full up -d --build --wait
```

The first run takes a few minutes, because it downloads and builds the images. The command returns once the app is ready.

| Address | What |
|---|---|
| <http://localhost:8081> | The website |
| <http://localhost:8080> | The API, through the load balancer |
| <http://localhost:3000> | Grafana, see the [observability guide](observability-guide.md) |

Stop the app started from the IDE first: both use port 8080, and the same database. To change a port, or the folder of the frontend, see [.env.sample](../.env.sample).

```bash
docker compose --profile full logs -f app    # logs
docker compose --profile full down           # stop; the data stays
```

This setup is for your own machine. Its passwords are in `compose.yaml`.

## Apply a change in `.env`

Docker Compose reads `.env`, not `.env.sample`. If you have no `.env` yet, copy the sample once: `cp .env.sample .env`.

After changing an `APP_*` value, replace only the app. The databases, the website and Grafana keep running:

```bash
docker compose up -d app
```

The API is unavailable until the app has started again. It is ready when <http://localhost:8080/actuator/health/readiness> shows `UP`.

Check the limits that the running container has:

```bash
docker stats --no-stream food-app-app-1 food-app-app-2
docker inspect food-app-app-1 --format "cpus={{.HostConfig.NanoCpus}} memory={{.HostConfig.Memory}}"
```

`cpus` is in billionths of a CPU, so `700000000` is 0.7. `memory` is in bytes.

| You changed | Run |
|---|---|
| An `APP_*` value | `docker compose up -d app` |
| `SPRING_BOOT_PORT` | `docker compose up -d lb` |
| Another port, or several things | `docker compose --profile full up -d --wait`, which replaces only what changed |
| Java code | `docker compose up -d --build app` |
| Frontend code, or `FRONTEND_DIR` | `docker compose --profile full up -d --build --wait` |

- `docker compose restart app` does **not** apply a change in `.env`: it restarts the old container with its old values.
- `docker compose down` is not needed.

## Run more or fewer app containers

Set `APP_REPLICAS` in `.env`, then run `docker compose up -d app`. The default is 2.

```mermaid
flowchart LR
    B[Browser] --> F[Website] --> L["Load balancer<br/>nginx, port 8080"]
    L --> A1[App 1]
    L --> A2[App 2]
    A1 --> D[("PostgreSQL, Redis,<br/>photo storage")]
    A2 --> D
```

nginx gives each request to the next container in turn, and notices within seconds when one is added or removed. Its settings are in [load-balancer.conf](../docker/load-balancer.conf). To see which container answered:

```bash
docker compose logs --tail 20 lb
```

- `APP_CPUS`, `APP_MEMORY` and `APP_DB_POOL_SIZE` are for **each** container. Two with 1 CPU and a pool of 10 use up to 2 CPUs and 20 connections.
- `--wait` returns when at least one container is ready. The others may still be starting.

## Tune the app

Set these in `.env`, then [apply the change](#apply-a-change-in-env).

| Variable | Default | Meaning |
|---|---|---|
| `APP_REPLICAS` | `2` | Number of app containers |
| `APP_CPUS` | `2` | Most CPUs each app container may use. `0.5` is half of one |
| `APP_MEMORY` | `1g` | Memory limit of the container |
| `APP_HEAP_PERCENT` | `75` | Share of that memory for the Java heap |
| `APP_TOMCAT_THREADS` | `200` | Requests handled at the same time |
| `APP_DB_POOL_SIZE` | `10` | Connections to PostgreSQL |
| `APP_JAVA_OPTS` | empty | More JVM options, such as `-XX:+UseG1GC` |

Change one value at a time, and compare the dashboards before and after:

| You see | Try |
|---|---|
| CPU at its limit (*JVM* dashboard, or `docker stats`) | More `APP_CPUS`, or more `APP_REPLICAS` |
| Heap nearly full after garbage collection | More `APP_MEMORY` |
| The container restarts, with exit code 137 | More `APP_MEMORY`, or a lower `APP_HEAP_PERCENT`: the memory outside the heap didn't fit |
| Requests wait for a database connection, and PostgreSQL is not busy | A larger `APP_DB_POOL_SIZE`. PostgreSQL allows 100 connections in total |
| Requests wait for a thread, and the CPU is not busy | More `APP_TOMCAT_THREADS` |

- The app starts more slowly with fewer CPUs: in one test 25 seconds with two, 38 with one.
- Below 2 CPUs or about 1.8 GB of memory, Java chooses its simplest garbage collector, which stops the app while it works. `-XX:+UseG1GC` chooses the one for servers.
- Creating a photo's preview can take about 200 MB, and two can run at once. Keep that in mind when you lower the memory.
- These values apply to Docker Compose only. Those of the cluster are in the `ops` repo, in `gitops/envs/local/food-app/values.yaml`.
