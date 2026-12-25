# Stay logged in

> **Use cases:** UC-002 · **Requirements:** FR-AUTH-02 · **Status:** COMPLETED
> **Key code:** [SessionConfig](../../src/main/java/com/roulette/food_app/config/SessionConfig.java), [AuthController](../../src/main/java/com/roulette/food_app/controller/AuthController.java), [application.properties](../../src/main/resources/application.properties)

## Overview

A user who has logged in stays logged in, whichever server handles each request, and doesn't need their password again when they come back within two weeks (FR-AUTH-02). After that the session expires and they must log in again. Someone on a shared computer can untick "Keep me logged in", so that the login ends with the browser.

This repository provides the sessions. The checkbox and the expiry message are in the separate `food-app-frontend` repository.

## How to use it

`POST /api/auth/login` takes an optional `keepLoggedIn` field:

| `keepLoggedIn` | Cookie | Session ends after |
|---|---|---|
| `true`, or omitted | Survives closing the browser | 14 days without a request |
| `false` | Removed when the browser closes | 12 hours without a request |

Signing up always keeps the user logged in.

```bash
curl -i -c cookies.txt http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"asha@example.com","password":"s3cret-pass","keepLoggedIn":true}'
```

```
HTTP/1.1 200
Set-Cookie: XSRF-TOKEN=<token>; Path=/; SameSite=Lax
Set-Cookie: SESSION=<session id>; Max-Age=2147483647; Expires=<date>; Path=/; HttpOnly; SameSite=Lax

{"id":1,"name":"Asha Rao","email":"asha@example.com"}
```

With `"keepLoggedIn":false` the `SESSION` cookie has no `Max-Age` or `Expires`.

Once the session has expired, `GET /api/auth/me` and every protected endpoint return `401`.

## How it works

Spring Session replaces the servlet container's in-memory sessions with sessions stored in Redis. Its filter runs before Spring Security and wraps the request, so `request.getSession()` and Spring Security work as before, but read and write Redis.

```mermaid
sequenceDiagram
    participant B as Browser
    participant S1 as Server 1
    participant R as Redis
    participant S2 as Server 2

    B->>S1: POST /api/auth/login
    Note over S1: Checks the password, then AuthController establishSession()
    S1->>R: save session (user, 14-day timeout)
    S1-->>B: 200, SESSION cookie
    B->>S2: GET /api/auth/me with SESSION cookie
    S2->>R: load session
    R-->>S2: user
    S2->>R: update last request time, restart the timeout
    S2-->>B: 200, user
```

1. **Our code sets the lifetime.** `AuthController` `establishSession()` saves the login, sets the session's timeout, and for a kept login sets a request attribute that Spring Session's cookie serializer reads.
2. **The framework writes the cookie.** With that attribute the cookie is persistent. Without it, the browser drops the cookie when it closes.
3. **The framework restarts the timeout** on every request that carries the cookie.
4. **Redis removes expired sessions** by itself. The cookie may still be in the browser, but it no longer matches anything, so the request is anonymous and gets `401`.

In the frontend, `AuthContext` asks `/api/auth/me` when the app loads and when its tab becomes visible again. If any request gets `401` while a user is logged in, the login page opens with "Your session has expired. Please log in again." If the server can't be reached when the app loads, it offers a retry instead of the login page.

## Business rules and behaviour

- A login on one server is valid on all of them, and survives a server restart.
- Both timeouts count from the last request, not from the login. A user who keeps coming back is never asked to log in again.
- Logging in again gives the session a new ID and the lifetime chosen in that login.
- If a stored session can't be read after an upgrade, the user has to log in again.

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| Sessions in Redis | PostgreSQL; sticky sessions; JWT | Every request reads the session, and Redis keeps that load off the main database and expires sessions itself. Sticky sessions lose logins when a server stops. A JWT can't be ended on the server, which logout needs (UC-003) | One more service to run. Without it nobody can log in or stay logged in |
| An instance only for sessions, with `noeviction` and append-only persistence | Share it with a future cache | A cache may drop entries when memory is full; dropping a session logs someone out | A second instance when a cache is added |
| A persistent cookie that far outlives the session | A cookie that lasts 14 days | The cookie is only sent at login, so a 14-day one would sign out an active user after 14 days | An expired session's cookie stays in the browser, where it is useless |
| Ignore session attributes that can't be read | Spring Session's default, which fails the request | Sessions outlive deployments. A changed class would otherwise cause a `500` on every request until the cookie was cleared | Users with such a session log in again |

## Data model

Each session is a Redis hash at `food-app:session:sessions:<session id>`. It holds the creation time, last request time, timeout and the Spring Security login, and Redis deletes it at the timeout. The login contains the user's ID, name and email, but not the password hash. Attributes use Java serialization, so classes stored in the session must be `Serializable`.

## Configuration

| Environment variable | Default | Effect |
|---|---|---|
| `SPRING_DATA_REDIS_HOST` | `localhost` | Redis server |
| `SPRING_DATA_REDIS_PORT` | `REDIS_SESSIONS_PORT`, or `6379` | Redis port |
| `SPRING_DATA_REDIS_PASSWORD` | none | Redis password |
| `SESSION_KEPT_TIMEOUT` | `14d` | Lifetime of a kept login without requests |
| `SESSION_BROWSER_TIMEOUT` | `12h` | The same for a login that isn't kept |
| `REDIS_SESSIONS_PORT` | `6379` | Local port of the Redis container in [compose.yaml](../../compose.yaml) |

A changed timeout applies to new logins. In local development the application starts Redis from `compose.yaml`. **Every other environment needs a Redis instance before this version is deployed.**

## Security

- The `SESSION` cookie is `HttpOnly`, and the `COOKIE_SAME_SITE` and `COOKIE_SECURE` settings described in [Sign up and log in](UC-001-sign-up-and-log-in.md) apply to it.
- **Redis must only be reachable by the application.** Whoever can read it can take over sessions, and whoever can write to it can make the application deserialize Java objects of their choice. The local container has no password and listens on `127.0.0.1` only.

**Known risks**

- There is no maximum lifetime. A stolen session cookie works for as long as it is used at least every 14 days.

## Testing

| Acceptance criterion | Tests |
|---|---|
| Another server accepts the login | `loginOnOneServerIsValidOnAnother` (starts a second server) |
| A user returning after a week is still logged in | `userReturningAfterAWeekIsStillLoggedIn`, `keptLoginSurvivesClosingTheBrowser`, `eachRequestRestartsTheTimeout` |
| An expired session requires a new login | `expiredSessionIsRejectedUntilTheUserLogsInAgain`, `loginThatIsNotKeptEndsWithTheBrowserAndExpiresSooner` |

`loginIsKeptWhenTheRequestDoesNotSay` and `sessionThatCanNoLongerBeReadOnlyRequiresANewLogin` cover the default and the upgrade case. All are in [SessionTests](../../src/test/java/com/roulette/food_app/controller/SessionTests.java). Docker must be running:

```bash
sh mvnw test -Dtest=SessionTests
```

The frontend has no automated tests.

## Limitations and future work

- **There is no logout.** UC-003 adds it; deleting the session from Redis will end it on every server.
- **When Redis is unavailable**, requests with a session cookie fail with `500` after at most a few seconds, and nobody can log in.

## Related

- [Requirements](../requirements.md): UC-001, UC-002 and UC-003
- [Sign up and log in](UC-001-sign-up-and-log-in.md)
- [PRD](../PRD.md): section 6.1, Accounts and sessions

## History

- 2026-12-25 · UC-002 · sessions moved to Redis; 14-day logins; "Keep me logged in"
