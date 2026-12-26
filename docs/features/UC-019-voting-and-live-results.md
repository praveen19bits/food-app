# Voting and live results

> **Use cases:** UC-019 to UC-029, UC-040 to UC-043 · **Requirements:** FR-VOT-01 to FR-VOT-07, FR-RES-01 to FR-RES-04, FR-ABU-01 to FR-ABU-04 · **Status:** COMPLETED
> **Key code:** [VoteService](../../src/main/java/com/roulette/food_app/service/VoteService.java), [VoteRateLimiter](../../src/main/java/com/roulette/food_app/service/VoteRateLimiter.java), [RoundSnapshots](../../src/main/java/com/roulette/food_app/service/RoundSnapshots.java), [RoundController](../../src/main/java/com/roulette/food_app/controller/RoundController.java)

## Overview

Each member has one vote per round and can change it until the round closes (FR-VOT-01 to FR-VOT-03). A vote counts once, however often a weak network or an impatient finger repeats it (FR-VOT-05). Members watch the counts change about every second, and see their own vote at once (FR-RES-01, FR-RES-03). Nobody sees who voted for what (FR-RES-04). A member who floods the app with votes is slowed down without affecting anyone else (FR-ABU-01 to FR-ABU-04).

## How to use it

| Method and path | Who may call it | Success | Errors |
|---|---|---|---|
| `PUT /api/rounds/{roundId}/vote` | Members | `200` | `400` restaurant not in the round, `404` not in the group, `409` voting closed, `429` too fast |
| `GET /api/rounds/{roundId}` | Members | `200`, never rate-limited | `404` not in the group |

For `cookies.txt` and `$TOKEN`, see [Groups and invitations](UC-004-groups-and-invitations.md#how-to-use-it).

```bash
curl -b cookies.txt -H "X-XSRF-TOKEN: $TOKEN" -X PUT http://localhost:8080/api/rounds/5/vote \
  -H 'Content-Type: application/json' -d '{"restaurantId":13}'
```

```json
{"restaurantId":13,"name":"Mario's Pizzeria"}
```

Changing a vote is the same request with another restaurant. `GET /api/rounds/5` returns the counts in `options` and the caller's own choice in `myVote`; the full object is in [Rounds](UC-012-rounds.md#how-to-use-it).

| Situation | Status | `detail` |
|---|---|---|
| Voting after the close | `409` | `Voting closed at 12:15. Winner: Mario's Pizzeria` |
| The same, without a winner | `409` | `Voting closed at 12:15. No decision today` |
| Too many votes | `429`, with `Retry-After: 1` | `You're voting too fast, please slow down` |

## How it works

```mermaid
sequenceDiagram
    participant B as Ben's browser
    participant S as VoteService
    participant R as Redis
    participant D as PostgreSQL

    B->>S: PUT /api/rounds/5/vote {"restaurantId":13}
    S->>R: is there a vote left in Ben's allowance?
    alt no
        S-->>B: 429
    else yes
        S->>D: is Ben a member, and is 13 in the round?
        S->>D: SELECT round FOR SHARE, if it is open
        alt open
            S->>D: INSERT vote ... ON CONFLICT DO UPDATE
            S-->>B: 200
        else closed, and Ben's stored vote is 13
            S-->>B: 200, it did count
        else closed
            S-->>B: 409 "Voting closed at 12:15. Winner: ..."
        end
    end
```

1. **The rate limit comes first**, so rejected votes never reach the database. A Lua script in Redis keeps one number per member: the time at which their allowance of ten votes is full again. Redis runs a script as a whole, so simultaneous votes can't slip past it.
2. **The lock** (`FOR SHARE`) lets members vote at the same time, while closing the round waits for all of them; see [Rounds](UC-012-rounds.md#how-it-works).
3. **One SQL statement** saves a first vote, a changed vote and a repeated one. The primary key `(round_id, user_id)` makes a second row impossible.
4. **A repeated vote after the close** is compared with the stored one. If they are the same, the vote was in time and the member is told that it counted (UC-024).

**Live counts.** `RoundSnapshots` reads a round with its counts at most once a second per server, and every viewer on that server shares the result. While one request counts, the others wait for it instead of counting too. The member's own vote is read from the database every time, so it is never old (BR-16).

## Business rules and behaviour

- One vote per member and round (BR-05). The last request to arrive decides (BR-06).
- No vote after the close (BR-07).
- Counts are at most about two seconds old for a viewer who asks every second: one from the cache and one until the next request. BR-16 allows five.
- Ten votes at once, then one per second (BR-15). Every submission counts towards the limit, including repeated ones. Viewing never does.
- The limit applies per member across all servers.
- If Redis can't be reached, votes are accepted without a limit. They are still counted once.

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| `PUT` for voting | `POST` | Repeating it changes nothing, so clients can retry safely | None |
| Browsers ask every second | WebSockets or server-sent events | Any server can answer, and a lost request doesn't matter | More requests |
| A cache in each server's memory | A shared cache in Redis | No network call, and nothing else to run | Each server counts for itself, so two servers may briefly show different counts |
| Voting goes on without the rate limiter | Refuse votes | The limit protects against abuse, not the result | No protection during an outage of Redis |

## Data model

`vote`; see the [database design](../database-design.md#db-06). Rate limits are Redis keys, `food-app:vote-limit:<email>`, that expire after at most ten seconds.

## Security

- Responses contain counts and the caller's own vote. No endpoint returns the votes of others.
- Votes are stored with the member's ID, so whoever can read the database can see them.

## Testing

| Use case | Tests |
|---|---|
| UC-019, UC-025, UC-028 | [VoteTests](../../src/test/java/com/roulette/food_app/controller/VoteTests.java) `voteIsRecordedAndShownToTheVoterAtOnce` |
| UC-020, UC-023 | `simultaneousVotesOfOneMemberCountOnce`; [SchemaTests](../../src/test/java/com/roulette/food_app/repository/SchemaTests.java) `memberHasOneVotePerRound` |
| UC-021, UC-026, UC-027 | `changedVoteMovesFromOneRestaurantToTheOther`, `onlyTheFinalChoiceCounts` |
| UC-022 | `lateVoteIsRejectedNamingTheTimeAndWinner`, `lateVoteInAnUndecidedRoundIsToldSo`, `votesRacingWithTheCloseAreEitherCountedOrRejected` |
| UC-024 | `retryAfterTheCloseOfAVoteThatCountedIsConfirmed` |
| UC-029 | `resultsNeverRevealWhoVoted` |
| UC-040, UC-042 | [VoteRateLimitTests](../../src/test/java/com/roulette/food_app/controller/VoteRateLimitTests.java) `burstOfTenIsAcceptedAndTheNextVoteIsToldToSlowDown`, `floodGetsAboutOneVoteASecondAndNoAdvantage` |
| UC-041 | `viewingIsNotLimitedAndDoesNotUseUpVotes` |
| UC-043 | `othersVoteAtNormalSpeedDuringAFlood` |

```bash
sh mvnw test -Dtest='VoteTests,VoteRateLimitTests,SchemaTests'
```

## Limitations and future work

- The vote latency target (NFR-01, 99% within 300 ms) is not proven. In local load tests the 99th percentile was between about 100 and 225 ms in some runs, and 375 to 985 ms in others, soon after a server had started.
- 5,000 simultaneous viewers of one round (UC-027) have not been tested.
- If a member votes for A and then B, and a delayed repeat of A arrives last, A counts.

## Related

- [Requirements](../requirements.md): UC-019 to UC-029, UC-040 to UC-043
- [PRD](../PRD.md): sections 6.5 Votes, 6.6 Results and 6.10 Abuse protection
- [Rounds](UC-012-rounds.md)

## History

- 2026-12-26 · UC-019 to UC-029, UC-040 to UC-043 · first version
