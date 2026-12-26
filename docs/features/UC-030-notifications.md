# Notifications

> **Use cases:** UC-030, UC-031, UC-032 · **Requirements:** FR-NOT-01 to FR-NOT-03 · **Status:** COMPLETED
> **Key code:** [NotificationService](../../src/main/java/com/roulette/food_app/service/NotificationService.java), [BackgroundJobs](../../src/main/java/com/roulette/food_app/service/BackgroundJobs.java), [NotificationSender](../../src/main/java/com/roulette/food_app/service/NotificationSender.java), [NotificationController](../../src/main/java/com/roulette/food_app/controller/NotificationController.java)

## Overview

When a round closes, every member of the group is told the result once: "Today's lunch: Mario's Pizzeria" or "No decision today" (FR-NOT-01, FR-NOT-02). Members see it in the app, under the bell. A message that can't be delivered is tried again, then set aside, and never holds up the others (FR-NOT-03).

There is no push or email yet. The PRD leaves a real provider for later, and a stand-in takes its place.

## How to use it

Nothing has to be triggered: closing a round is enough. `GET /api/notifications` returns the logged-in user's results of the last seven days, newest first, at most 20.

```bash
curl -b cookies.txt http://localhost:8080/api/notifications
```

```json
[{"roundId":5,"groupId":1,"groupName":"Team 42",
  "message":"Today's lunch: Mario's Pizzeria","closedAt":"2026-12-25T06:45:00Z"}]
```

For `cookies.txt`, see [Sign up and log in](UC-001-sign-up-and-log-in.md). To review messages that were set aside, an operator reads the database:

```sql
SELECT round_id, user_id, attempts, last_error FROM notification WHERE status = 'FAILED';
```

## How it works

Two jobs run every second on every server. The first creates one row per member, the second sends the rows that are due.

```mermaid
sequenceDiagram
    participant Q as Queue job
    participant D as PostgreSQL
    participant W as Send job
    participant P as NotificationSender

    Q->>D: closed rounds that are not queued yet
    loop 10,000 members at a time
        Q->>D: INSERT notification ... ON CONFLICT DO NOTHING
    end
    Q->>D: mark the round as queued
    loop 1,000 messages at a time
        W->>D: SELECT due messages FOR UPDATE SKIP LOCKED
        W->>P: send
        W->>D: SENT, or try again later
    end
```

1. **Each batch is a transaction of its own.** If a server stops halfway, its unfinished batch is undone, and another server continues after the last member who has a row.
2. **`SKIP LOCKED`** makes servers skip rows that another one is working on, so they share the work without waiting for each other.
3. **The primary key** `(round_id, user_id)` makes a second notification for the same round impossible (UC-031).
4. **A failed message** is tried again after 15 and 30 seconds, then after 1 and 2 minutes. After the fifth attempt it becomes `FAILED`.

## Business rules and behaviour

- One notification per member and round (BR-11).
- Members who join after a round was queued are not told about it.
- 200,000 members must be told within five minutes (NFR-08). In the local test it took 24 to 39 seconds with the stand-in sender.

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| Rows in PostgreSQL as the queue | A message broker | The table proves that nobody was told twice, and there is nothing else to run | Up to 200,000 rows per round |
| Queue after the close, in a job | Within the close | The owner doesn't wait (UC-016) | The message comes a second or two later |
| An interface for sending | Call a provider directly | A push provider can be added without changing the jobs | None |

## Data model

`notification`, and `lunch_round.notifications_queued_at`; see the [database design](../database-design.md#db-09).

## Testing

| Use case | Tests |
|---|---|
| UC-030 | [NotificationTests](../../src/test/java/com/roulette/food_app/controller/NotificationTests.java) `everyMemberIsToldTheWinnerOnce`, `roundWithoutVotesIsAnnouncedAsNoDecision`, `newMemberDoesNotSeeOlderResults`; [LargeGroupTests](../../src/test/java/com/roulette/food_app/service/LargeGroupTests.java) |
| UC-031 | `temporaryFailureIsRetriedAndDeliveredOnce`, `interruptedQueueingContinuesWithoutDuplicates` |
| UC-032 | `permanentFailureIsSetAsideWithoutHoldingUpOthers` |

```bash
sh mvnw test -Dtest='NotificationTests,LargeGroupTests'
```

## Limitations and future work

- Members have to open the app to see a result.
- With a real provider, a crash between sending and saving could send a message twice, unless the provider recognizes the round and user IDs that `NotificationSender` receives.
- Which notifications a user has seen is kept in the browser, not on the server.
- Old rows are never deleted.

## Related

- [Requirements](../requirements.md): UC-030 to UC-032
- [PRD](../PRD.md): section 6.7, Notifications
- [Rounds](UC-012-rounds.md), [Operations](UC-044-operations.md), which alerts on messages that were set aside

## History

- 2026-12-26 · UC-030 to UC-032 · first version
