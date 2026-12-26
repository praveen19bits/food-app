# Restaurants

> **Use cases:** UC-009, UC-010, UC-011 · **Requirements:** FR-RST-01 to FR-RST-03 · **Status:** COMPLETED
> **Key code:** [RestaurantController](../../src/main/java/com/roulette/food_app/controller/RestaurantController.java), [RestaurantService](../../src/main/java/com/roulette/food_app/service/RestaurantService.java), [RestaurantRequest](../../src/main/java/com/roulette/food_app/dto/RestaurantRequest.java)

## Overview

Each group has one list of restaurants, which its owner maintains (FR-RST-01, BR-12). The list is reused for every round (BR-18). Members can look at a restaurant's cuisine, rating, menu and today's opening hours before they vote (FR-RST-02). These details are only a help: if they are slow or unavailable, members still see the names and can still vote (FR-RST-03).

## How to use it

| Method and path | Who may call it | Success | Errors |
|---|---|---|---|
| `GET /api/groups/{groupId}/restaurants` | Members | `200`, IDs and names | |
| `GET /api/groups/{groupId}/restaurants/details` | Members | `200` | `503` not available right now |
| `GET /api/rounds/{roundId}/restaurants` | Members | `200`, details of the restaurants in the round | `503` not available right now |
| `POST /api/groups/{groupId}/restaurants` | The owner | `201` | `400`, `403` |
| `PUT /api/groups/{groupId}/restaurants/{restaurantId}` | The owner | `200` | `400`, `403` |
| `DELETE /api/groups/{groupId}/restaurants/{restaurantId}` | The owner | `204` | `403` |

All respond `404` to users who are not in the group. For `cookies.txt` and `$TOKEN`, see [Groups and invitations](UC-004-groups-and-invitations.md#how-to-use-it).

### Add a restaurant

Everything but the name is optional.

```bash
curl -b cookies.txt -H "X-XSRF-TOKEN: $TOKEN" http://localhost:8080/api/groups/1/restaurants \
  -H 'Content-Type: application/json' \
  -d '{"name":"Udupi Krishna Bhavan","cuisine":"South Indian","rating":4.5,
       "openingHours":[{"dayOfWeek":1,"opensAt":"08:00","closesAt":"15:00"}],
       "menu":["Masala dosa","Idli"]}'
```

```json
{"id":13,"name":"Udupi Krishna Bhavan","cuisine":"South Indian","rating":4.5,
 "openToday":[{"opensAt":"08:00","closesAt":"15:00"}],
 "openingHours":[{"dayOfWeek":1,"opensAt":"08:00","closesAt":"15:00"}],
 "menu":["Masala dosa","Idli"]}
```

`openToday` contains today's hours in the group's time zone; this response is from a Monday. `PUT` takes the same body and replaces everything, so fields that are left out become empty. The two endpoints for details return a list of the same objects.

## How it works

Names and details are separate requests, so that a page never waits for the details. Reading details is limited in two ways, and both protect voting:

```mermaid
sequenceDiagram
    participant B as Browser
    participant S as RestaurantService
    participant D as PostgreSQL

    B->>S: GET /api/rounds/5/restaurants
    alt 4 reads are already running on this server
        S-->>B: 503 "Details not available right now"
    else
        S->>D: SET LOCAL statement_timeout = '1s'
        S->>D: read restaurants, hours and menus
        alt too slow, or failed
            S-->>B: 503 "Details not available right now"
        else
            S-->>B: 200 with details
        end
    end
```

1. **Our semaphore** in `RestaurantService` `readDetails()` allows four reads at a time per server. The connection pool has ten connections, so six always remain for rounds and votes.
2. **PostgreSQL** ends each query after a second. `SET LOCAL` applies to this transaction only.
3. **The frontend** shows a placeholder on `503` and tries again later.

Hibernate loads the hours and menus of the whole list with one query each (`default_batch_fetch_size`), not with one per restaurant.

## Business rules and behaviour

- Changes apply to future rounds. A round that has been opened keeps its restaurants and their names, even if one is renamed or removed (UC-009). Its other details are always the current ones.
- The rating is between 0 and 5 with one decimal. The owner enters it.
- A restaurant can have several opening hours per day, for example lunch and dinner. A closing time before the opening time means after midnight.
- Limits: 100 characters for a name or menu item, 50 for the cuisine, 100 menu items and 21 opening hours.

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| Details in requests of their own | Include them in the round | The vote buttons don't depend on them (UC-011) | One more request |
| Refuse a fifth simultaneous read | Let it wait | Waiting requests would hold threads while the database is slow | See the first limitation below |
| Mark removed restaurants (`removed_at`) | Delete them | Past rounds refer to them | Every query of the list has to filter them |

## Data model

`restaurant`, `opening_hours` and `menu_item`; see the [database design](../database-design.md#db-12).

## Testing

All in [RestaurantTests](../../src/test/java/com/roulette/food_app/controller/RestaurantTests.java):

| Use case | Tests |
|---|---|
| UC-009 | `ownerEditsAndRemovesRestaurants`, `changesApplyToFutureRoundsOnly`, `onlyTheOwnerManagesTheList`, `ownerCannotChangeAnotherGroupsRestaurant`, `invalidRestaurantIsRejectedNamingTheProblem` |
| UC-010 | `addedRestaurantAppearsOnTheListWithItsDetails` |
| UC-011 | `roundAndVotingWorkWhileDetailsAreUnavailable` |

```bash
sh mvnw test -Dtest=RestaurantTests
```

## Limitations and future work

- When more than four members ask for details on one server at the same moment, some see "Details not available right now" although nothing is wrong. The frontend's next attempt usually succeeds.
- Details are stored by the app itself. If they come from an external service one day, the same limits belong around that call.

## Related

- [Requirements](../requirements.md): UC-009 to UC-011
- [PRD](../PRD.md): section 6.3, Restaurants
- [Rounds](UC-012-rounds.md), [Voting and live results](UC-019-voting-and-live-results.md)

## History

- 2026-12-26 · UC-009 to UC-011 · first version
