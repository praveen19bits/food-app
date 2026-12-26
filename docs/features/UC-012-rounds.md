# Rounds

> **Use cases:** UC-012, UC-013, UC-014, UC-015, UC-016, UC-017, UC-018 · **Requirements:** FR-RND-01 to FR-RND-07 · **Status:** COMPLETED
> **Key code:** [RoundController](../../src/main/java/com/roulette/food_app/controller/RoundController.java), [RoundService](../../src/main/java/com/roulette/food_app/service/RoundService.java), [RoundCloser](../../src/main/java/com/roulette/food_app/service/RoundCloser.java), [BackgroundJobs](../../src/main/java/com/roulette/food_app/service/BackgroundJobs.java)

## Overview

A round is one decision about lunch. The owner opens it once a day, members vote, and it closes at its closing time or when the owner ends it early (FR-RND-01, FR-RND-02). The restaurant with the most votes wins, and a tie is decided at random (FR-RND-03). Without votes the result is "No decision today" (FR-RND-07). Past rounds stay visible (FR-RND-05).

## How to use it

| Method and path | Who may call it | Success | Errors |
|---|---|---|---|
| `POST /api/groups/{groupId}/rounds` | The owner | `201` | `400` closing time has passed, `403`, `409` already a round today or no restaurants |
| `GET /api/rounds/{roundId}` | Members | `200` | |
| `POST /api/rounds/{roundId}/close` | The owner | `200`, also if already closed | `403` |
| `GET /api/groups/{groupId}/rounds` | Members | `200`, 20 past rounds, newest first | |

All respond `404` to users who are not in the group. For `cookies.txt` and `$TOKEN`, see [Groups and invitations](UC-004-groups-and-invitations.md#how-to-use-it).

### Open a round

Both fields are optional. The closing time is in the group's time zone and defaults to 12:15 (BR-03).

```bash
curl -b cookies.txt -H "X-XSRF-TOKEN: $TOKEN" http://localhost:8080/api/groups/1/rounds \
  -H 'Content-Type: application/json' -d '{"closingTime":"12:30","title":"Friday lunch"}'
```

```json
{"id":5,"groupId":1,"groupName":"Team 42","owner":true,"timeZone":"Asia/Kolkata",
 "title":"Friday lunch","date":"2026-12-25","status":"OPEN",
 "closesAt":"2026-12-25T07:00:00Z","closedAt":null,
 "options":[{"restaurantId":13,"name":"Mario's Pizzeria","votes":0},
            {"restaurantId":14,"name":"Sakura Kitchen","votes":0}],
 "myVote":null,"winner":null,"tied":[]}
```

`GET /api/rounds/5` returns the same object with current counts.

### Close it early

```bash
curl -b cookies.txt -H "X-XSRF-TOKEN: $TOKEN" -X POST http://localhost:8080/api/rounds/5/close
```

The response is the round with `"status":"CLOSED"`, `closedAt` and, for example, `"winner":{"restaurantId":13,"name":"Mario's Pizzeria"}`. After a tie, `tied` lists the restaurants the winner was drawn from. `winner` stays `null` for "No decision today". The frontend asks for confirmation before it sends this request.

### Past rounds

```bash
curl -b cookies.txt http://localhost:8080/api/groups/1/rounds
```

```json
{"rounds":[{"id":5,"date":"2026-12-25","title":"Friday lunch",
            "closedAt":"2026-12-25T06:25:00Z","winner":"Mario's Pizzeria"}],
 "nextBefore":null}
```

If `nextBefore` is a date, `?before=<date>` returns the next page.

## How it works

A round is closed by whoever first notices that it is over: a job that runs every second on every server, a member who opens it or votes too late, or the owner. A lock on the round makes sure that only one of them decides.

```mermaid
sequenceDiagram
    participant V as Vote in progress
    participant C as RoundCloser
    participant D as PostgreSQL
    participant J as Notification job

    V->>D: SELECT round FOR SHARE, then save the vote
    C->>D: SELECT round FOR UPDATE
    Note over C,D: waits until the vote is saved, and keeps new votes out
    V->>D: commit
    D-->>C: round is locked
    C->>D: count the votes, pick the winner, set CLOSED
    C->>D: commit
    J->>D: find closed rounds without notifications
```

1. **PostgreSQL's row locks** make the count final. `FOR SHARE` lets votes run side by side, and `FOR UPDATE` waits for all of them.
2. **`RoundCloser` `pickWinner()`** takes the highest count and draws with `SecureRandom` if several restaurants have it.
3. **Spring's `@Transactional`** commits the status and the winner together, so nobody sees a closed round without its result.
4. **Notifications come later**, from a job of their own; see [Notifications](UC-030-notifications.md). The owner therefore gets the result at once, whatever the size of the group (UC-016).

Whether the closing time has passed is decided by the database's clock, so servers with slightly different clocks agree.

## Business rules and behaviour

- Only the owner opens and closes rounds (BR-01, BR-04).
- A group has one round per day in its own time zone (BR-02). A round that was closed early still counts. The unique key on group and date also decides between simultaneous requests.
- Opening a round copies the current restaurants, so later changes to the list don't affect it.
- `closedAt` is the closing time if the round closed by itself, even when that was noticed a moment later.
- Closing twice returns the first result.

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| Every server looks for due rounds each second | One scheduled task per round | Nothing is lost when a server stops | A small query per second and server |
| The winner is drawn when closing, and stored | Draw it in the browser | Everybody sees the same winner | None |
| Lock the round | Check its status only | A vote could otherwise be saved after the winner was determined | Closing waits for votes in progress |

## Data model

`lunch_round` and `round_option`; see the [database design](../database-design.md#db-04).

## Configuration

`app.jobs.enabled=false` turns off all background jobs on a server. The tests use it. Rounds then close only when somebody opens them.

## Testing

| Use case | Tests |
|---|---|
| UC-012 | [RoundTests](../../src/test/java/com/roulette/food_app/controller/RoundTests.java) `roundOpensWithTheGroupsRestaurantsAndClosesAt1215ByDefault`, `ownerChoosesTheClosingTimeAndTitle`, `secondRoundOnTheSameDayIsRejectedForEveryone`, `simultaneousStartsOpenOneRound`, `onlyTheOwnerOpensARound`, `roundNeedsARestaurant` |
| UC-013 | `roundIsClosedOnceItsTimeHasPassed`; [BackgroundJobsTests](../../src/test/java/com/roulette/food_app/service/BackgroundJobsTests.java) |
| UC-014 | `ownerClosesEarlyAndTheMostVotedRestaurantWins`, `closingTwiceKeepsTheResult`, `memberCannotCloseTheRound` |
| UC-015 | `tieIsReportedAndWonByOneOfTheTiedRestaurants`, `tieIsNotAlwaysWonByTheSameRestaurant`; [WinnerTests](../../src/test/java/com/roulette/food_app/service/WinnerTests.java) |
| UC-016 | [LargeGroupTests](../../src/test/java/com/roulette/food_app/service/LargeGroupTests.java) |
| UC-017 | `historyShowsClosedRoundsNewestFirst`, `longHistoryIsReadPageByPage` |
| UC-018 | `roundWithoutVotesEndsWithoutAWinner` |

```bash
sh mvnw test -Dtest='RoundTests,WinnerTests,BackgroundJobsTests,LargeGroupTests'
```

The confirmation before closing and the spinning wheel are in the frontend, which has no automated tests.

## Limitations and future work

- A constant stream of votes might delay an early close, because votes share the lock that closing waits for. This has not been measured.
- A round can't be reopened, and its closing time can't be changed.

## Related

- [Requirements](../requirements.md): UC-012 to UC-018
- [PRD](../PRD.md): section 6.4, Rounds
- [Voting and live results](UC-019-voting-and-live-results.md), [Notifications](UC-030-notifications.md)

## History

- 2026-12-26 · UC-012 to UC-018 · first version
