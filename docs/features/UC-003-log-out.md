# Log out

> **Use cases:** UC-003 · **Requirements:** FR-AUTH-03 · **Status:** COMPLETED
> **Key code:** [SecurityConfig](../../src/main/java/com/roulette/food_app/config/SecurityConfig.java), [SessionConfig](../../src/main/java/com/roulette/food_app/config/SessionConfig.java), [SessionTests](../../src/test/java/com/roulette/food_app/controller/SessionTests.java)

## Overview

A logged-in user can log out, which ends that login on every server at once (FR-AUTH-03). A copy of the old session cookie is useless afterwards. The user's logins on other devices are not affected.

This repository provides the endpoint. The "Log out" button is in the header of the separate `food-app-frontend` repository.

## How to use it

| Method and path | Who may call it | Success | Errors |
|---|---|---|---|
| `POST /api/auth/logout` | Anyone, with a CSRF token | `204`, no body | Without a matching CSRF token: `403` when logged in, `401` when not |

The request has no body. It must send the value of the `XSRF-TOKEN` cookie in an `X-XSRF-TOKEN` header. A frontend on another host can't read that cookie, so it takes the value from the `X-XSRF-TOKEN` header of an earlier response. After [logging in](UC-001-sign-up-and-log-in.md) with `curl -c cookies.txt`, in a POSIX shell:

```bash
curl -i -b cookies.txt -X POST http://localhost:8080/api/auth/logout \
  -H "X-XSRF-TOKEN: $(awk '/XSRF-TOKEN/ {print $7}' cookies.txt)"
```

```
HTTP/1.1 204
X-XSRF-TOKEN: <token>
Set-Cookie: XSRF-TOKEN=; Expires=Thu, 01 Jan 1970 00:00:10 GMT; Path=/; SameSite=Lax
Set-Cookie: SESSION=; Max-Age=0; Expires=Thu, 1 Jan 1970 00:00:00 GMT; Path=/; HttpOnly; SameSite=Lax
```

`cookies.txt` still holds the old session ID, because the command only reads the file. Using it again shows that the session has ended:

```bash
curl -i -b cookies.txt http://localhost:8080/api/auth/me
```

The response is `401`.

## How it works

Spring Security's `LogoutFilter` handles the request, so there is no controller method. `SecurityConfig` `securityFilterChain()` only sets the path and the `204` response. Sessions are kept in Redis and nowhere else (see [Stay logged in](UC-002-stay-logged-in.md)), so deleting one there ends it on every server.

```mermaid
sequenceDiagram
    participant B as Browser
    participant S1 as Server 1
    participant R as Redis
    participant S2 as Server 2

    B->>S2: POST /api/auth/logout with SESSION cookie and CSRF token
    Note over S2: CsrfFilter compares the token with its cookie
    Note over S2: LogoutFilter invalidates the session
    S2->>R: delete session
    S2-->>B: 204, remove SESSION and XSRF-TOKEN cookies
    B->>S1: GET /api/auth/me with a copy of the old cookie
    S1->>R: load session
    R-->>S1: nothing
    S1-->>B: 401
```

1. **The framework checks the CSRF token** before it looks at the logout.
2. **The framework ends the session.** `LogoutFilter` invalidates it, and Spring Session deletes its key from Redis and removes the `SESSION` cookie from the browser.
3. **The framework answers.** `HttpStatusReturningLogoutSuccessHandler` returns `204` in place of Spring Security's default redirect to a login page.

In the frontend, `AuthContext` `logout()` forgets the user only after the server has answered, and the login page opens. If the request fails, the header says so and the user can try again.

## Business rules and behaviour

- Logging out ends one login. The same user's other browsers and devices stay logged in.
- Logging out of a session that has already ended also returns `204`.
- A request that is still running when the user logs out can't bring the session back: Spring Session refuses to save a session that is no longer in Redis. If the logout happens in the middle of a save, an incomplete session is left behind. `SessionConfig` `ignoreIncompleteSessions()` treats it as no session, so it gets a `401` and is deleted.
- Logging out in one browser window logs out its other windows, which share the cookies. They notice on their next request.

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| Spring Security's logout | A method in `AuthController` | It already clears the session, the login and the CSRF token | The endpoint is configured in `SecurityConfig`, not listed in the controller |
| Require a CSRF token | Exempt logout, as for login | Another site could otherwise log users out | The client needs the token first |
| `204` when the session has already ended | `401` | The user is logged out either way | A client can't tell the two apart |
| End only the current login | End all the user's logins | FR-AUTH-03 is about the user's current session | A login on a lost device can't be ended from another one |

## Security

- The session is deleted on the server. Removing the cookie is only tidying up, and nothing depends on it.
- `SESSION` is `HttpOnly`, so the frontend can't remove it itself. Logging out always needs the server.

## Testing

| Acceptance criterion | Tests |
|---|---|
| Logging out invalidates the session on all servers | `logoutEndsTheSessionOnEveryServer` (starts a second server) |
| The old session token is rejected by any server | `logoutEndsTheSessionOnEveryServer`, `protectedEndpointsRejectALoggedOutSession`, `requestStillRunningDuringLogoutDoesNotReviveTheSession`, `sessionLeftIncompleteByASaveDuringLogoutCountsAsLoggedOut` |

`logoutRemovesTheSessionCookieFromTheBrowser`, `logoutLeavesTheUsersOtherLoginsAlone`, `logoutSucceedsWhenTheSessionHasAlreadyEnded`, `logoutInASecondWindowReportsThatTheSessionHasEnded`, `logoutWithoutACsrfTokenIsRejectedAndKeepsTheSession`, `frontendOnAnotherOriginCanLogOut` and `unknownOriginIsRefused` cover the other behaviour. All are in [SessionTests](../../src/test/java/com/roulette/food_app/controller/SessionTests.java). Docker must be running:

```bash
sh mvnw test -Dtest=SessionTests
```

The frontend has no automated tests.

## Limitations and future work

- **There is no "log out on all devices".** No use case covers it yet.

## Related

- [Requirements](../requirements.md): UC-003
- [Sign up and log in](UC-001-sign-up-and-log-in.md) and [Stay logged in](UC-002-stay-logged-in.md)
- [PRD](../PRD.md): section 6.1, Accounts and sessions

## History

- 2026-12-25 · UC-003 · first version of logout
