# Simulated payments

> **Use cases:** UC-038, UC-039 · **Requirements:** FR-PAY-01, FR-PAY-02 · **Status:** COMPLETED
> **Key code:** [PaymentController](../../src/main/java/com/roulette/food_app/controller/PaymentController.java), [PaymentService](../../src/main/java/com/roulette/food_app/service/PaymentService.java), [PaymentRequest](../../src/main/java/com/roulette/food_app/dto/PaymentRequest.java)

## Overview

A member records a payment for their lunch (FR-PAY-01). It is simulated: no payment provider is involved and no money moves. A payment that is sent again, for example after a lost connection, is recorded once (FR-PAY-02).

## How to use it

| Method and path | Success | Errors |
|---|---|---|
| `POST /api/rounds/{roundId}/payments` | `201` new, `200` recorded before | `400` invalid amount, currency or key; `409` key used for another payment |
| `GET /api/rounds/{roundId}/payments` | `200`, the caller's own payments, newest first | |

Both are for members of the round's group and respond `404` to everyone else. For `cookies.txt` and `$TOKEN`, see [Groups and invitations](UC-004-groups-and-invitations.md#how-to-use-it).

The client creates a UUID for each payment, here with Node.js, and repeats it with every retry:

```bash
KEY=$(node -p 'crypto.randomUUID()')
curl -b cookies.txt -H "X-XSRF-TOKEN: $TOKEN" http://localhost:8080/api/rounds/5/payments \
  -H "Idempotency-Key: $KEY" \
  -H 'Content-Type: application/json' -d '{"amount":250.00,"currency":"INR"}'
```

```json
{"id":3,"amount":250.00,"currency":"INR","paidAt":"2026-12-25T07:55:03.123456Z"}
```

The same `curl` command again, with the same `$KEY`, returns the same payment with `200`.

## How it works

```mermaid
sequenceDiagram
    participant B as Browser
    participant S as PaymentService
    participant D as PostgreSQL

    B->>S: POST payment with key K
    S->>D: INSERT payment ... ON CONFLICT DO NOTHING
    S-->>B: 201, but the response is lost
    B->>S: POST payment with key K again
    S->>D: INSERT payment ... ON CONFLICT DO NOTHING
    Note over D: K exists, so nothing is inserted
    S->>D: read the payment with key K and the same details
    S-->>B: 200 with the first payment
```

**PostgreSQL's unique key** on user and idempotency key decides which request creates the payment. If two arrive at the same time, the second waits until the first has finished, and then finds its payment.

## Business rules and behaviour

- The amount is positive, with at most 10 digits before and 2 after the decimal point. The currency is an ISO 4217 code.
- Using a key again with another round, amount or currency is a `409`.
- A member can pay several times in a round, each time with a new key.
- Members see only their own payments.
- The API accepts payments in any round. The frontend offers them once a round has a winner.

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| A key chosen by the client | One payment per member and round | Only the client knows whether it is trying again or paying a second time | A client that creates a new key for a retry pays twice |

## Data model

`payment`; see the [database design](../database-design.md#db-11).

## Testing

All in [PaymentTests](../../src/test/java/com/roulette/food_app/controller/PaymentTests.java):

| Use case | Tests |
|---|---|
| UC-038 | `paymentIsRecordedAndShownToThePayerOnly`, `invalidPaymentIsRejectedNamingTheProblem`, `outsiderCannotPay` |
| UC-039 | `retryIsNotChargedAgain`, `simultaneousRetriesAreChargedOnce`, `keyCannotBeReusedForAnotherPayment`, `keyIsRequiredAndMustBeAUuid` |

```bash
sh mvnw test -Dtest=PaymentTests
```

## Limitations and future work

- There are no orders, so nothing checks what a payment is for. A real provider would also need a status for each payment, and refunds.

## Related

- [Requirements](../requirements.md): UC-038, UC-039
- [PRD](../PRD.md): section 6.9, Payments
- [Rounds](UC-012-rounds.md)

## History

- 2026-12-26 · UC-038, UC-039 · first version
