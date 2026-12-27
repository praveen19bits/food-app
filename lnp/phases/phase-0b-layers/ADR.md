# ADR: threads, pool and connections of one server

**Date:**
**Computer:** CPUs, memory, and what else was running

## Measured

| Step | Threads | Pool | PostgreSQL's limit | Ceiling, req/s | p99 | What was full |
|---|---|---|---|---|---|---|
| 1 | 5 | none | 100 | | | |
| 2 | 50 | none | 100 | | | |
| 3 | 50 | 2 | 100 | | | |
| 4 | 50 | 10 | 100 | | | |
| 5 | 50 | 30 | 100 | | | |
| 6 | 50 | 30 | 20 | | | |
| 7 | virtual | 10 | 100 | | | |
| 8 | virtual | none | 100 | | | |

## What I saw

*For each step: did my guess come true? Which panel showed it?*

## Decision

*Threads, pool size and PostgreSQL's limit that I would use, for how many servers.*

## Trade-off

*What gets worse if each of them is larger? What if it is smaller?*

## Explain it in two minutes

- Why does a pool help, when PostgreSQL could just open more connections?
- Why can a larger pool make the app slower?
- What do virtual threads improve, and what don't they?
- With a pool of 30 and PostgreSQL's limit of 100, how many servers can you start?
