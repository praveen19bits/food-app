# Groups and invitations

> **Use cases:** UC-004, UC-005, UC-006, UC-007, UC-008 · **Requirements:** FR-GRP-01 to FR-GRP-05 · **Status:** COMPLETED
> **Key code:** [GroupController](../../src/main/java/com/roulette/food_app/controller/GroupController.java), [InvitationController](../../src/main/java/com/roulette/food_app/controller/InvitationController.java), [GroupAccess](../../src/main/java/com/roulette/food_app/service/GroupAccess.java), [InvitationService](../../src/main/java/com/roulette/food_app/service/InvitationService.java), [MyGroupsService](../../src/main/java/com/roulette/food_app/service/MyGroupsService.java)

## Overview

A group is a set of people who decide together where to have lunch. Any logged-in user can create one and becomes its owner (FR-GRP-01). The owner shares an invite link, and whoever opens it while logged in joins the group (FR-GRP-02). "My groups" lists a user's groups and shows where voting is open and for how long (FR-GRP-03, FR-GRP-05). A group can grow to 200,000 members (FR-GRP-04).

This repository provides the JSON API. The pages are in the separate `food-app-frontend` repository.

## How to use it

| Method and path | Who may call it | Success | Errors |
|---|---|---|---|
| `POST /api/groups` | Any logged-in user | `201` | `400` invalid name or time zone |
| `GET /api/groups` | Any logged-in user | `200`, a list that may be empty | |
| `GET /api/groups/{groupId}` | Members | `200` | `404` |
| `POST /api/groups/{groupId}/invite` | The owner | `200` | `403` other members, `404` everyone else |
| `POST /api/invites/{code}/join` | Any logged-in user | `200`, also if already a member | `404` invalid code |

Every endpoint responds `401` without a login. Every `POST`, `PUT` and `DELETE` needs a CSRF token and responds `403` without one.

The examples run in a POSIX shell against a local app. First [log in](UC-001-sign-up-and-log-in.md) with `curl -c cookies.txt`, then keep the CSRF token at hand:

```bash
TOKEN=$(awk '/XSRF-TOKEN/ {print $7}' cookies.txt)
```

### Create a group

```bash
curl -b cookies.txt -H "X-XSRF-TOKEN: $TOKEN" http://localhost:8080/api/groups \
  -H 'Content-Type: application/json' -d '{"name":"Team 42","timeZone":"Asia/Kolkata"}'
```

```json
{"id":1,"name":"Team 42","timeZone":"Asia/Kolkata","ownerId":1}
```

### Invite people and join

```bash
curl -b cookies.txt -H "X-XSRF-TOKEN: $TOKEN" -X POST http://localhost:8080/api/groups/1/invite
```

```json
{"code":"q3Zr8mXv1bTn5cKd7LwYpA"}
```

The frontend turns the code into the link `/invite/<code>`. A logged-in user joins with:

```bash
curl -b cookies.txt -H "X-XSRF-TOKEN: $TOKEN" -X POST http://localhost:8080/api/invites/q3Zr8mXv1bTn5cKd7LwYpA/join
```

```json
{"id":1,"name":"Team 42","timeZone":"Asia/Kolkata","owner":false,"todaysRound":null}
```

`GET /api/groups/1` returns the same body. `todaysRound` is `{"id":5}` once the owner has opened a round today, also after it has closed.

`POST /api/groups/1/invite?replace=true` returns a new code, and the old one stops working.

### List my groups

```bash
curl -b cookies.txt http://localhost:8080/api/groups
```

```json
[{"id":1,"name":"Team 42","timeZone":"Asia/Kolkata","owner":true,
  "openRound":{"id":5,"closesAt":"2026-12-28T06:45:00Z"}}]
```

`openRound` is `null` when members can't vote. The frontend calculates the remaining time from `closesAt`.

## How it works

`GroupAccess` decides who may see and change a group. Every service for groups, rounds, votes, photos and payments asks it first, with the email from the session and never with a user ID from the request.

```mermaid
sequenceDiagram
    participant P as Priya's browser
    participant S as App
    participant D as PostgreSQL

    P->>S: POST /api/invites/{code}/join
    S->>D: find the group with this code
    alt no such code
        S-->>P: 404 "This invite link is not valid"
    else
        S->>D: INSERT membership ... ON CONFLICT DO NOTHING
        S->>D: load the group as Priya sees it
        S-->>P: 200 with the group
    end
```

1. **Spring Security** checks the login and the CSRF token before the controller is called.
2. **`InvitationService` `join()`** looks up the code and inserts the membership in one transaction.
3. **PostgreSQL** ignores a membership that exists already, because `(group_id, user_id)` is the primary key. Opening the link twice is therefore harmless.

`MyGroupsService` `list()` reads all groups of a user, with their open rounds, in one query. It starts from the index on `membership.user_id`, so the size of a group makes no difference to it.

## Business rules and behaviour

- The creator is the owner and the first member. Both are saved in one transaction, so a group never exists without them.
- Names have at most 100 characters and don't have to be unique.
- The time zone must be a known IANA name, such as `Asia/Kolkata`. An offset such as `+05:30` is refused, because it has no daylight saving time and closing times would shift.
- Whoever has the invite code can join (BR-13). A group has one code at a time, which doesn't expire.
- An outsider gets the same `404` for a group they are not in as for one that doesn't exist.
- A new group's restaurant list is empty; see [Restaurants](UC-009-restaurants.md).

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| One permanent code per group, which the owner can replace | Personal or expiring invites | One link can be posted in a chat | A leaked link works until it is replaced |
| Opening the link joins at once | Ask first | Fewer steps | A user joins without seeing the group first |
| `404` for outsiders, `403` for members who aren't the owner | `403` for both | A `403` would confirm to an outsider that the group exists (UC-005) | None |
| Access checks in one class | A check in each service | A rule can't be forgotten or differ between features | One query more per request |

## Data model

`lunch_group` and `membership`; see the [database design](../database-design.md#db-02). `lunch_group.invite_code` is unique and empty until the owner first asks for an invite.

## Security

- Invite codes are 128 random bits from `SecureRandom`, so they can't be guessed.
- The owner in a request body is ignored; the owner is always the logged-in user.

## Testing

| Use case | Tests |
|---|---|
| UC-004 | [GroupControllerTests](../../src/test/java/com/roulette/food_app/controller/GroupControllerTests.java), [GroupServiceTests](../../src/test/java/com/roulette/food_app/service/GroupServiceTests.java), [GroupRepositoryTests](../../src/test/java/com/roulette/food_app/repository/GroupRepositoryTests.java), [GroupCreationTransactionTests](../../src/test/java/com/roulette/food_app/service/GroupCreationTransactionTests.java) |
| UC-005 | [InvitationTests](../../src/test/java/com/roulette/food_app/controller/InvitationTests.java) |
| UC-006, UC-008 | [MyGroupsTests](../../src/test/java/com/roulette/food_app/controller/MyGroupsTests.java) |
| UC-007 | [LargeGroupTests](../../src/test/java/com/roulette/food_app/service/LargeGroupTests.java), with 200,000 members |

Docker must be running:

```bash
sh mvnw test -Dtest='Group*Tests,InvitationTests,MyGroupsTests,LargeGroupTests'
```

## Limitations and future work

- Members can't leave a group, and the owner can't remove them or hand over the group.
- Replacing the invite code doesn't remove anyone who joined with the old one.

## Related

- [Requirements](../requirements.md): UC-004 to UC-008
- [PRD](../PRD.md): section 6.2, Groups
- [Restaurants](UC-009-restaurants.md), [Rounds](UC-012-rounds.md)

## History

- 2026-12-26 · UC-004 to UC-008 · first version
