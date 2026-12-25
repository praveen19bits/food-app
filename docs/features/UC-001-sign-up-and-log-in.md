# Sign up and log in

> **Use cases:** UC-001 · **Requirements:** FR-AUTH-01 · **Status:** COMPLETED
> **Key code:** [AuthController](../../src/main/java/com/roulette/food_app/controller/AuthController.java), [AuthService](../../src/main/java/com/roulette/food_app/service/AuthService.java), [SecurityConfig](../../src/main/java/com/roulette/food_app/config/SecurityConfig.java)

## Overview

A person creates a Lunch Roulette account with their name, email and password, or logs in to an account they already have (FR-AUTH-01). Signing up also logs them in, so there is no second step before using the app. Every other feature depends on this one, because groups, votes and photos all belong to a known user.

This repository provides the JSON API. The login and sign-up page is in the separate `food-app-frontend` repository.

## How to use it

| Method and path | Who may call it | Success | Errors |
|---|---|---|---|
| `POST /api/auth/signup` | Anyone | `201` and a session | `400` invalid input, `409` email already registered |
| `POST /api/auth/login` | Anyone | `200` and a session | `400` invalid input, `401` wrong email or password |
| `GET /api/auth/me` | Anyone, but only useful with a session | `200` | `401` not logged in (empty body), `404` the account no longer exists |

The examples need the app running on port 8080. Docker must be running too, because `sh mvnw spring-boot:run` starts PostgreSQL and Redis from [compose.yaml](../../compose.yaml). They use a POSIX shell such as Git Bash, and `cookies.txt` plays the part of the browser's cookie store.

### Sign up

```bash
curl -i -c cookies.txt http://localhost:8080/api/auth/signup \
  -H 'Content-Type: application/json' \
  -d '{"name":"Asha Rao","email":"Asha@Example.com","password":"s3cret-pass"}'
```

```
HTTP/1.1 201
Set-Cookie: XSRF-TOKEN=<token>; Path=/; SameSite=Lax
Set-Cookie: SESSION=<session id>; Max-Age=2147483647; Expires=<date>; Path=/; HttpOnly; SameSite=Lax

{"id":1,"name":"Asha Rao","email":"asha@example.com"}
```

### Log in

```bash
curl -i -b cookies.txt -c cookies.txt http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"asha@example.com","password":"s3cret-pass"}'
```

The response is `200` with the same body as sign-up, and new `SESSION` and `XSRF-TOKEN` cookies. An optional `keepLoggedIn` field sets how long the login lasts; see [Stay logged in](UC-002-stay-logged-in.md).

### Get the current user

```bash
curl -i -b cookies.txt http://localhost:8080/api/auth/me
```

The response is `200` with the same body again. The frontend calls this when it loads, to find out whether the user is already logged in.

### Errors

Errors with a body use the standard problem format (`application/problem+json`). Validation errors add an `errors` list with one message per problem:

```json
{
  "title": "Validation Error",
  "status": 400,
  "detail": "Name is required; Email must be valid",
  "errors": ["Name is required", "Email must be valid"],
  "timestamp": "2026-12-24T11:39:26.540685900Z"
}
```

A rejected login always looks like this:

```json
{
  "title": "Authentication Failed",
  "status": 401,
  "detail": "Invalid email or password",
  "timestamp": "2026-12-24T11:39:26.281675Z"
}
```

## How it works

### Every request passes through the security filters first

Spring Security runs a chain of servlet filters before any controller. These are the ones that matter here, in order:

```
HTTP request
  │
  ├─ SecurityContextHolderFilter   → makes the user stored in the HTTP session available
  ├─ CorsFilter                    → answers preflight requests and refuses unknown origins
  ├─ CsrfFilter                    → checks the X-XSRF-TOKEN header on POST/PUT/DELETE
  │    └─ CsrfTokenResponseHandler (ours) → sends the token in a cookie and a header
  ├─ AnonymousAuthenticationFilter → marks a request with no user as anonymous
  ├─ ExceptionTranslationFilter    → turns "not logged in" into our 401
  ├─ AuthorizationFilter           → applies the access rules
  ▼
DispatcherServlet → AuthController
```

`SecurityConfig` `securityFilterChain()` sets the access rules:

- `/api/auth/signup`, `/api/auth/login`, `/api/auth/me` and `/actuator/health/**` are public.
- Everything else under `/api/**` and `/actuator/**` needs a logged-in user.
- Any other path is denied, because this application only serves an API.

Spring Security's own form login and HTTP Basic are turned off. `AuthController` does the login work, so that requests and responses are JSON. Spring Security does handle [logging out](UC-003-log-out.md).

### Logging in

```mermaid
sequenceDiagram
    participant C as Client
    participant F as Security filters
    participant A as AuthController
    participant M as AuthenticationManager
    participant U as CustomUserDetailsService
    participant D as PostgreSQL

    C->>F: POST /api/auth/login (email, password)
    Note over F: Public path, exempt from the CSRF check
    F->>A: login(LoginRequest)
    A->>M: authenticate(email, password)
    M->>U: loadUserByUsername(email)
    U->>D: find by normalised email
    D-->>U: user row
    U-->>M: AppUserPrincipal with BCrypt hash
    Note over M: Compares the password with the hash
    alt Password matches
        Note over M: Erases the hash from the principal
        M-->>A: authenticated token
        Note over A: establishSession(): new session ID and CSRF token, save the user in the session
        A-->>C: 200, SESSION and XSRF-TOKEN cookies, user
    else Unknown email or wrong password
        M-->>A: BadCredentialsException
        A-->>C: 401 "Invalid email or password", no session
    end
```

Most of this is Spring Security. Our code supplies three pieces:

- **The user lookup.** [CustomUserDetailsService](../../src/main/java/com/roulette/food_app/service/CustomUserDetailsService.java) loads the user. Spring's `DaoAuthenticationProvider` compares the password.
- **The principal.** [AppUserPrincipal](../../src/main/java/com/roulette/food_app/service/AppUserPrincipal.java) carries the ID, name and email, so the login response needs no second query.
- **The session.** `AuthController` `establishSession()` runs only after authentication succeeds, so a failed login never creates a session.

### Signing up

For `POST /api/auth/signup` with `{"name":"Asha Rao","email":"Asha@Example.com","password":"s3cret-pass"}`:

1. **The framework validates the input.** Spring MVC applies the Bean Validation rules on [SignupRequest](../../src/main/java/com/roulette/food_app/dto/SignupRequest.java). If any fail, [GlobalExceptionHandler](../../src/main/java/com/roulette/food_app/config/GlobalExceptionHandler.java) returns `400` and the controller method never runs.
2. **Our code creates the account.** `AuthService` `signup()` lower-cases the email to `asha@example.com`, checks that it is free, hashes the password and saves the user.
3. **The database settles races.** Two simultaneous sign-ups can both find the email free. The unique constraint `uk_app_user_email` rejects the second one, and `signup()` reports that as the same `409`.
4. **Our code logs the user in.** The controller builds an authenticated token with `ROLE_USER` and calls the same `establishSession()` as login. The password isn't checked again, because the user has just set it.

### The next request

The browser sends `SESSION` with `GET /api/auth/me`. `SecurityContextHolderFilter` makes the saved login available from the session, and Spring MVC passes it to `me()` as the `Authentication` argument. The method then reads the user from the database.

Without a session that argument is `null`, and `me()` returns `401` itself. The path is public, so the access rules don't do it.

## Business rules and behaviour

**Input rules**

| Field | Rule | Message |
|---|---|---|
| `name` (sign-up) | Not blank | Name is required |
| | At most 100 characters | Name must be at most 100 characters |
| `email` | Not blank | Email is required |
| | Valid format; surrounding spaces are not accepted | Email must be valid |
| | At most 191 characters | Email must be at most 191 characters |
| `password` | Not blank | Password is required |
| | At least 8 characters (sign-up only) | Password must be at least 8 characters |
| | At most 72 bytes in UTF-8 (sign-up only) | Password must be at most 72 bytes |

**Behaviour** (FR-AUTH-01)

- Email letter case never matters. `Asha@Example.com` and `asha@example.com` are the same account, for both sign-up and login.
- Spaces around the name are removed before it is saved.
- Signing up with a registered email returns `409`, and neither an account nor a session is created.
- A login with an unregistered email gets the same status and message as one with a wrong password.
- A login password over 72 bytes is rejected like any wrong password, with `401`.
- Both signing up and logging in replace an existing session ID and CSRF token.

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| Server-side session with an `HttpOnly` cookie | Tokens such as JWT held by the frontend | JavaScript can't read the session ID, and ending a session on the server takes effect at once, which logout needs (UC-003) | Servers must share a session store ([UC-002](UC-002-stay-logged-in.md)) |
| Log in through a JSON controller | Spring Security's form login filter | Sign-up and login share one JSON style and one error format | The controller must do what the filter would have done. `establishSession()` calls the `SessionAuthenticationStrategy` for this reason, and removing that call would allow session fixation |
| Limit passwords to 72 bytes and enforce it at login too | Pre-hash long passwords, or use another algorithm | BCrypt ignores everything after byte 72. Spring's encoder refuses to hash a longer password but still matches one on its first 72 bytes. [BoundedBCryptPasswordEncoder](../../src/main/java/com/roulette/food_app/config/BoundedBCryptPasswordEncoder.java) closes that gap | Very long passphrases are refused |
| Normalise the email in `AuthService` `normalizeEmail()` | A case-insensitive database column or index | One small function, used by every lookup | Code that writes emails without it could create duplicates that differ only in case |
| Exempt sign-up and login from CSRF checks | Require a token there too | A client can log in without first fetching a token | Another site could try to submit a login on a visitor's behalf |

## Data model

This feature owns the `app_user` table, mapped by [UserEntity](../../src/main/java/com/roulette/food_app/entity/UserEntity.java) and [BaseEntity](../../src/main/java/com/roulette/food_app/entity/BaseEntity.java).

| Column | Type | Notes |
|---|---|---|
| `id` | `bigint` | Primary key, generated by the database |
| `name` | `varchar(100)` | |
| `email` | `varchar(191)` | Stored in lower case; unique (`uk_app_user_email`) |
| `password_hash` | `varchar(100)` | 60-character BCrypt hash, including its salt |
| `created_at` | `timestamp with time zone` | Set by JPA auditing |
| `updated_at` | `timestamp with time zone` | Set by JPA auditing |

Every column is `NOT NULL`. There is no migration script: Hibernate creates and updates the table at startup (`spring.jpa.hibernate.ddl-auto=update`). Sessions are not in the database; they are in Redis, as described in [Stay logged in](UC-002-stay-logged-in.md).

## Configuration

These are set in [application.properties](../../src/main/resources/application.properties), which also reads a local `.env` file.

| Environment variable | Default | Effect |
|---|---|---|
| `COOKIE_SAME_SITE` | `Lax` | `SameSite` value of the session and CSRF cookies. A frontend on a different site needs `None` |
| `COOKIE_SECURE` | `false` | Sends both cookies over HTTPS only. Set it to `true` in every HTTPS deployment; browsers require it with `SameSite=None` |
| `APP_CORS_ALLOWED_ORIGINS` | empty | Comma-separated frontend origins that may call the API with cookies |
| `VITE_PORT` | `5173` | `http://localhost:<port>` is always an allowed origin |

Session timeouts and the Redis connection are covered in [Stay logged in](UC-002-stay-logged-in.md).

In local development the frontend's dev server forwards `/api` to this application. The browser sees a single origin, so the defaults work.

## Security

- **Session fixation.** Login and sign-up change the session ID, so an ID planted in someone's browser beforehand is useless afterwards. The CSRF token is replaced at the same moment.
- **CSRF.** Every state-changing request except sign-up and login must send the `XSRF-TOKEN` cookie's value in an `X-XSRF-TOKEN` header. A logged-in request without it gets `403`. Responses carry the same value in an `X-XSRF-TOKEN` header, for a frontend on another host, which can't read the cookie. Only origins allowed by `CorsConfig` can read that header.
- **Password storage.** Only the salted BCrypt hash is stored. It is erased from the principal after login, so it doesn't stay in the session.
- **Password exposure.** Requests mask the password in `toString()`, and rejected values are kept out of validation responses and logs. `application.properties` also pins one Spring logger to `INFO`, because at `DEBUG` it would print rejected passwords.
- **Finding registered emails.** Login gives nothing away in its response. `DaoAuthenticationProvider` also checks a dummy hash for unknown emails, so response times stay similar.

**Known risks**

- Sign-up does reveal whether an email is registered, through its `409`. That gives the user a clear error, as the acceptance criteria require.
- Nothing limits login attempts, so passwords can be guessed repeatedly.
- The `409` log line contains the email address, which is personal data.

## Testing

| Acceptance criterion | Tests |
|---|---|
| Sign-up creates an account and logs the user in | `signupCreatesAccountAndLogsUserIn`, `signupStoresNormalizedEmailAndHashedPassword` |
| Correct credentials authenticate the user | `loginWithCorrectCredentialsAuthenticatesUserAndEstablishesSession`, `loginIgnoresEmailLetterCase` |
| A wrong password is rejected with a clear error and no session | `loginWithWrongPasswordIsRejectedAndCreatesNoSession`, `loginRejectsAPasswordThatOnlyMatchesInItsFirst72Bytes` |
| A registered email, in any letter case, can't sign up again | `signupRejectsDuplicateEmail`, `signupRejectsRegisteredEmailInAnyLetterCase`, `signupRejectsRegisteredEmailInDifferentLetterCase`, `signupLosingARaceForTheSameEmailIsRejectedAsDuplicate`, `databaseRejectsASecondAccountWithTheSameEmail` |
| Invalid input is rejected with a message naming the problem | `signupRejectsInvalidInputNamingTheProblem`, `signupAcceptsPasswordsAtBothLengthLimits` |
| An unregistered email gets the same error as a wrong password | `loginForUnknownEmailIsRejectedExactlyLikeAWrongPassword` |

The security behaviour has its own tests: `loginReplacesTheCallersExistingSessionId`, `loginReplacesTheCallersExistingCsrfToken`, `rejectedPasswordIsNeitherReturnedNorLogged`, `passwordsAreNotLoggedWhenWebDebugLoggingIsOn`, `passwordIsMaskedWhenRequestsAreLogged` and `authenticatedPrincipalDoesNotKeepThePasswordHash`.

They are in [AuthControllerTests](../../src/test/java/com/roulette/food_app/controller/AuthControllerTests.java) (the full HTTP API), [AuthServiceTests](../../src/test/java/com/roulette/food_app/service/AuthServiceTests.java), [UserRepositoryTests](../../src/test/java/com/roulette/food_app/repository/UserRepositoryTests.java) and [PasswordExposureTests](../../src/test/java/com/roulette/food_app/service/PasswordExposureTests.java). The controller and repository tests start PostgreSQL and Redis in containers, so Docker must be running:

```bash
sh mvnw test -Dtest='AuthControllerTests,AuthServiceTests,UserRepositoryTests,PasswordExposureTests'
```

The CORS rules are covered by `frontendOnAnotherOriginCanLogOut` and `unknownOriginIsRefused` in [SessionTests](../../src/test/java/com/roulette/food_app/controller/SessionTests.java). No test covers the `404` from `/api/auth/me`.

## Limitations and future work

- **A frontend on a different site depends on third-party cookies.** Browsers that block them don't send the session cookie, even with `COOKIE_SAME_SITE=None`. Hosting both under one domain, such as `app.example.com` and `api.example.com`, avoids this.
- **There is no email verification, password reset or password change.** No use case covers them yet.

## Related

- [Requirements](../requirements.md): UC-001
- [Stay logged in](UC-002-stay-logged-in.md) and [Log out](UC-003-log-out.md)
- [PRD](../PRD.md): section 6.1, Accounts and sessions

## History

- 2026-12-25 · UC-003 · logout added, described in its own document; a frontend on a different origin can now call endpoints that need a CSRF token
- 2026-12-25 · UC-002 · sessions moved to Redis; the session cookie is now `SESSION`; login accepts `keepLoggedIn`
- 2026-12-24 · UC-001 hardening (PR #4) · session ID and CSRF token replaced at login and sign-up; passwords limited to 72 bytes; passwords kept out of logs and error responses
- 2026-12-22 · UC-001 · first version of sign-up, login and current user
