# ADR: several servers behind a load balancer

**Date:**
**Computer:** CPUs, memory, and what else was running

## Measured

| Step | Servers | Ceiling, req/s | p99 | CPU of each server | PostgreSQL CPU | What was full |
|---|---|---|---|---|---|---|
| 1 | 1 | | | | | |
| 2 | 2 | | | | | |

One server stopped during the journey, failed requests:

## What I saw

*Did the ceiling double? Was the load spread evenly?*

## Decision

*How many servers, and why.*

## Trade-off

*What does the load balancer cost, and what can fail now that could not before?*

## Explain it in two minutes

- Why can any server answer any request? What would break if sessions were in memory?
- What is the difference between a larger server and more servers?
- With a pool of 10 and PostgreSQL's limit of 100, how many servers can you start?
- What is the next limit?
