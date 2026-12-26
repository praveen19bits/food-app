# Lunch Roulette Database Design

> **Status:** Approved · **Last updated:** 2026-12-26 · **Database:** PostgreSQL 19, schema managed by Hibernate `ddl-auto`
> **Source:** [requirements.md](requirements.md), [PRD.md](PRD.md)

The database stores who belongs to which group, which restaurants a group can choose from, and what each daily round decided. The central idea is that the hard promises (one round per day, one vote per member, one notification per member) are unique keys. A retry or a race then hits the same row instead of creating a second one.

## Story

| Area | What happens | Rules that shape the data | Source |
|---|---|---|---|
| Accounts | A user signs up and logs in | Email is unique in any letter case | UC-001 |
| Groups | A user creates a group and owns it; others join with an invite | One owner; up to 200,000 members; default closing time is in the group's time zone | UC-004, UC-005, UC-007, BR-03, BR-13 |
| Restaurants | The owner keeps a list of restaurants with menu, rating and opening hours | One list per group; an edit applies to future rounds | UC-009, UC-010, BR-12, BR-18 |
| Rounds | The owner opens a round; it closes on time or early; the app picks a winner | One round per group per day; no votes means "No decision today"; past winners stay visible | UC-012 to UC-018, BR-02, BR-09, BR-10 |
| Votes | A member votes, changes the vote, and retries on a weak network | One vote per member per round; nothing changes after close; voters stay hidden | UC-019 to UC-029, BR-05 to BR-08 |
| Notifications | Every member hears the result once | One per member per round; 200,000 within 5 minutes; failures are set aside | UC-030 to UC-032, BR-11, NFR-08 |
| Photos | A member adds lunch photos to a round | JPEG or PNG, up to 10 MB, kept for 90 days | UC-033 to UC-037, BR-14 |
| Payments | A member makes a simulated payment | A retry never charges twice; the amount is positive | UC-038, UC-039 |

## Model

| Entity | What it is | Why it is its own table |
|---|---|---|
| `app_user` | A person with a login | Exists already (UC-001) |
| `lunch_group` | A group that decides together | Has its own name, owner, time zone and invite code |
| `membership` | A user's place in a group | Users and groups are many-to-many |
| `restaurant` | A place on one group's list | Is voted on, edited and removed |
| `opening_hours`, `menu_item` | A restaurant's hours and dishes | Several per restaurant |
| `lunch_round` | One decision on one day | Has its own state, closing time and winner |
| `round_option` | A restaurant as offered in one round | Freezes the list for that round |
| `vote` | A member's choice in a round | A verb that must be stored |
| `notification` | One result message to one member | Is delivered, retried and set aside individually |
| `photo` | A lunch photo in a round | Has its own uploader, file and retention |
| `payment` | One simulated payment | Must be recorded exactly once |

| Relationship | Read both ways | Type | Stored as |
|---|---|---|---|
| user – group (membership) | A user joins many groups; a group has many users | M:N | junction table `membership` |
| user – group (owner) | A user owns many groups; a group has one owner | 1:N | `lunch_group.owner_id` |
| group – restaurant | A group lists many restaurants; a listed restaurant belongs to one group | 1:N | `restaurant.group_id` |
| restaurant – hours, menu | A restaurant has many of each; each belongs to one restaurant | 1:N | `restaurant_id` in each |
| group – round | A group has many rounds; a round belongs to one group | 1:N | `lunch_round.group_id` |
| round – restaurant (offered) | A round offers many restaurants; a restaurant is offered in many rounds | M:N | junction table `round_option` |
| round – restaurant (winner) | A round has at most one winner; a restaurant wins many rounds | 1:N, optional | `lunch_round.winner_restaurant_id` |
| user – round (vote) | A user votes in many rounds; a round has many voters | M:N | junction table `vote` |
| user – round (notification) | A user is notified about many rounds; a round notifies many users | M:N | junction table `notification` |
| round, user – photo, payment | Many photos and payments per round and per user | 1:N | `round_id`, `user_id` in each |

**Not stored here:**

- Login sessions (UC-002, UC-003) and vote rate limits (UC-040): short-lived, and changed on nearly every request. Sessions are already in Redis.
- Vote counts, tied restaurants, time left and "No decision today": derived, see [DB-07](#db-07).
- Photo files: in object storage, see [DB-10](#db-10).
- Orders and dishes chosen: a non-goal of the PRD (BR-17).

## ER diagram

### Groups and restaurants

```mermaid
erDiagram
    app_user ||--o{ lunch_group : owns
    app_user ||--o{ membership : "joins with"
    lunch_group ||--o{ membership : has
    lunch_group ||--o{ restaurant : lists
    restaurant ||--o{ opening_hours : "is open at"
    restaurant ||--o{ menu_item : serves

    app_user {
        bigint id PK
        varchar name
        varchar email UK "lower case"
        varchar password_hash
        timestamptz created_at
        timestamptz updated_at
    }
    lunch_group {
        bigint id PK
        varchar name
        bigint owner_id FK
        varchar time_zone "e.g. Asia/Kolkata"
        varchar invite_code UK "null = no invite yet"
        timestamptz created_at
        timestamptz updated_at
    }
    membership {
        bigint group_id PK, FK
        bigint user_id PK, FK
        timestamptz created_at "joined at"
        timestamptz updated_at
    }
    restaurant {
        bigint id PK
        bigint group_id FK
        varchar name
        varchar cuisine
        numeric rating "0.0 to 5.0"
        timestamptz removed_at "null = on the list"
        timestamptz created_at
        timestamptz updated_at
    }
    opening_hours {
        bigint restaurant_id PK, FK
        smallint day_of_week PK "1 = Monday"
        time opens_at PK
        time closes_at
    }
    menu_item {
        bigint restaurant_id PK, FK
        integer position PK
        varchar name
    }
```

### Rounds, votes and what follows

```mermaid
erDiagram
    lunch_group ||--o{ lunch_round : holds
    restaurant |o--o{ lunch_round : wins
    lunch_round ||--o{ round_option : offers
    restaurant ||--o{ round_option : "is offered as"
    round_option ||--o{ vote : receives
    app_user ||--o{ vote : casts
    lunch_round ||--o{ notification : announces
    app_user ||--o{ notification : gets
    lunch_round ||--o{ photo : collects
    app_user ||--o{ photo : uploads
    lunch_round ||--o{ payment : "is paid for in"
    app_user ||--o{ payment : makes

    lunch_round {
        bigint id PK
        bigint group_id FK
        date round_date "unique with group_id"
        varchar title
        timestamptz closes_at
        varchar status "OPEN, CLOSED"
        timestamptz closed_at
        bigint winner_restaurant_id FK "null = open, or no decision"
        timestamptz notifications_queued_at
        timestamptz created_at
        timestamptz updated_at
    }
    round_option {
        bigint round_id PK, FK
        bigint restaurant_id PK, FK
        varchar restaurant_name "as it was that day"
        timestamptz created_at
        timestamptz updated_at
    }
    vote {
        bigint round_id PK, FK
        bigint user_id PK, FK
        bigint restaurant_id FK
        timestamptz created_at
        timestamptz updated_at
    }
    notification {
        bigint round_id PK, FK
        bigint user_id PK, FK
        varchar status "PENDING, SENT, FAILED"
        integer attempts
        timestamptz next_attempt_at
        text last_error
        timestamptz created_at
        timestamptz updated_at
    }
    photo {
        bigint id PK
        bigint round_id FK
        bigint user_id FK
        text object_key
        text preview_key
        varchar content_type
        integer size_bytes
        timestamptz removed_at "null = available"
        timestamptz created_at
        timestamptz updated_at
    }
    payment {
        bigint id PK
        bigint user_id FK
        bigint round_id FK
        uuid idempotency_key "unique with user_id"
        numeric amount
        varchar currency
        timestamptz created_at
        timestamptz updated_at
    }
```

## Design decisions

| ID | Decision | Driven by |
|---|---|---|
| [DB-01](#db-01) | Follow the conventions of `app_user` | UC-001 |
| [DB-02](#db-02) | The owner is a column on the group, and also a member | UC-004, BR-01 |
| [DB-03](#db-03) | One reusable invite code per group | UC-005 |
| [DB-04](#db-04) | One round per day is a unique key on the group's local date | BR-02, BR-03 |
| [DB-05](#db-05) | Each round freezes its list of restaurants | UC-009, UC-017 |
| [DB-06](#db-06) | One vote row per member per round, updated in place | BR-05, BR-06, UC-023 |
| [DB-07](#db-07) | Counts are computed, not stored | UC-026, UC-027 |
| [DB-08](#db-08) | Voting and closing lock the round row | BR-07, UC-024 |
| [DB-09](#db-09) | One notification row per member, created after the close | UC-016, UC-031 |
| [DB-10](#db-10) | Photo files in object storage; rows outlive the files | UC-033, UC-037 |
| [DB-11](#db-11) | Payments carry a key chosen by the client | UC-039 |
| [DB-12](#db-12) | Restaurants are removed softly | UC-009, UC-017 |
| [DB-13](#db-13) | Index only what the stories query | NFR-01, NFR-04 |
| [DB-14](#db-14) | No partitioning or sharding yet | NFR-03, UC-007 |

<a id="db-01"></a>
### DB-01: Follow the conventions of `app_user`

- **Need:** `app_user` exists and holds accounts (UC-001).
- **Decision:** Keep it unchanged. New entities get a `BIGINT` identity key, singular `snake_case` names, and `created_at` and `updated_at` from `BaseEntity`. Statuses are text with a `CHECK`. Junction tables use their two foreign keys as the primary key.
- **Why:** One style across the schema, and `BaseEntity` works as it is. A junction row has no identity apart from its pair, so a separate `id` would only add an index.
- **Rejected:** UUID keys. IDs are created in one database, and every request checks membership, so guessing an ID gains nothing.
- **Cost:** Some rows carry an `updated_at` that never changes. Junction entities need an `@EmbeddedId`.

<a id="db-02"></a>
### DB-02: The owner is a column on the group, and also a member

- **Need:** Every group has one owner, who also votes (UC-004, BR-01, BR-12).
- **Decision:** `lunch_group.owner_id` is `NOT NULL`. Creating a group also inserts the owner's `membership` row, in the same transaction.
- **Why:** The column guarantees exactly one owner. The membership row lets "my groups", voting and notifications treat the owner like everyone else.
- **Rejected:** A `role` in `membership`. It allows a group with no owner, and preventing two needs an extra partial unique index.
- **Cost:** The two facts could disagree. The application must never delete the owner's membership.
- **Revisit when:** A group may have several administrators.

<a id="db-03"></a>
### DB-03: One reusable invite code per group

- **Need:** Anyone with a valid link or code can join (UC-005, BR-13).
- **Decision:** `lunch_group.invite_code`, unique and random, empty until the owner asks for one. The link contains the same code.
- **Why:** The story shares one link in a team chat, so one code per group is enough. It's stored readable because the owner has to see it again.
- **Rejected:** An `invite` table with expiry and usage limits, which no requirement mentions.
- **Cost:** Replacing the code invalidates the old link for everyone.
- **Revisit when:** Invites expire or are personal (open question 1).

<a id="db-04"></a>
### DB-04: One round per day is a unique key on the group's local date

- **Need:** At most one round per group per day, closing at 12:15 in the group's time zone by default (BR-02, BR-03).
- **Decision:** `lunch_group.time_zone` holds the zone name. `lunch_round.round_date` holds the local date, unique together with `group_id`. `closes_at` is an exact instant.
- **Why:** "Today" differs between Tokyo and Kolkata, so the date has to be calculated in the group's zone and stored. The unique key stops two simultaneous "Start round" taps.
- **Rejected:** Checking for today's round in the application only: two requests can both find none.
- **Cost:** A round closed early still uses up its day, which is what BR-02 says.
- **Revisit when:** Q3 of the PRD changes to several rounds per day.

<a id="db-05"></a>
### DB-05: Each round freezes its list of restaurants

- **Need:** Edits to the list apply to *future* rounds (UC-009), and past winners stay visible (UC-017).
- **Decision:** Opening a round copies the group's current restaurants into `round_option`, with their names. A vote references `(round_id, restaurant_id)` in that table.
- **Why:** Removing Mario's at noon must not change a running vote, and renaming it must not rewrite last month's result. The foreign key also makes it impossible to vote for another group's restaurant.
- **Rejected:** Votes that reference `restaurant` directly. The options of a running round would then move with every edit.
- **Cost:** A few extra rows per round. That the copied restaurants belong to the round's group, and that the winner is one of the options, is ensured by the one place in the code that writes each.

<a id="db-06"></a>
### DB-06: One vote row per member per round, updated in place

- **Need:** Exactly one vote, changeable until close, and a triple tap counts once (BR-05, BR-06, UC-020, UC-021, UC-023).
- **Decision:** The primary key of `vote` is `(round_id, user_id)`. Voting is `INSERT … ON CONFLICT (round_id, user_id) DO UPDATE`.
- **Why:** The first vote, a changed vote and a retry are the same statement, and none of them can create a second row, even when they run at the same time.
- **Rejected:** A new row per tap, counting the latest. Every count would have to filter old rows, and one bot could write thousands.
- **Cost:** No history of changed votes, which no requirement asks for. The last request to *arrive* wins (open question 2).

<a id="db-07"></a>
### DB-07: Counts are computed, not stored

- **Need:** Live counts every second, at most 5 seconds old, for up to 5,000 viewers (UC-026, UC-027, NFR-02).
- **Decision:** Count `vote` rows with the index on `(round_id, restaurant_id)`. Tied restaurants are the options with the highest count. "No decision today" is a closed round without a winner.
- **Why:** A stored count can drift from the votes. Counting 200,000 votes took about 50 ms in a local container. The allowed lag means one query per second per round can serve every viewer from a cache.
- **Rejected:** A counter per restaurant. Every voter in a 200,000-member group would update the same few rows and wait for each other, which works against NFR-01.
- **Cost:** UC-027 needs a short-lived cache in front of the query. Each server keeps one in its own memory for a second, so there is one query per second per round *and server*. The session Redis, which must never evict keys, is not involved.
- **Revisit when:** Measured count queries on the largest group take too long.

<a id="db-08"></a>
### DB-08: Voting and closing lock the round row

- **Need:** No vote after close, but a retry of a vote that was saved in time still succeeds (BR-07, UC-022, UC-024).
- **Decision:** A vote takes a shared lock on the round (`FOR SHARE`) and checks that `status` is `OPEN` and `closes_at` is in the future. Closing takes `FOR UPDATE`, counts, and sets the status and winner in one transaction. When a vote arrives after close, compare it with the stored row: the same restaurant means "vote counted", anything else is rejected.
- **Why:** Shared locks don't block other voters, but the close waits for votes in progress. The winner is therefore always calculated from the final votes.
- **Rejected:** Checking the status without a lock. A vote could be saved after the winner was calculated.
- **Cost:** The database can't enforce this rule by itself, so it needs a concurrency test.

<a id="db-09"></a>
### DB-09: One notification row per member, created after the close

- **Need:** Closing answers in under 200 ms, 200,000 members are notified within 5 minutes, each once, and failures don't block others (UC-016, UC-030 to UC-032, NFR-08).
- **Decision:** Closing only updates the round. A worker finds closed rounds without `notifications_queued_at`, inserts one `notification` per member in batches, and then sets that column. Workers send `PENDING` rows and retry at `next_attempt_at`. After the last attempt a row becomes `FAILED` and waits for review.
- **Why:** Inserting 200,000 rows during the close would take too long (about 9 seconds in a local container). The primary key `(round_id, user_id)` lets a crashed worker start over without creating duplicates. The text isn't stored, because it follows from the round.
- **Rejected:** A message queue as the only record. It can't prove that nobody was notified twice (UC-031), and it's another system to run.
- **Cost:** The largest table: up to 200,000 rows per round (open question 3).
- **Revisit when:** A real push provider is added. A crash between sending and saving `SENT` could then send twice, unless the provider accepts `(round_id, user_id)` as an idempotency key.

<a id="db-10"></a>
### DB-10: Photo files in object storage; rows outlive the files

- **Need:** Photos up to 10 MB, fast previews worldwide, and removal after 90 days with a "no longer available" message (UC-033 to UC-037).
- **Decision:** Store the keys of the photo and its preview, not the files. The retention job deletes the files, clears both keys and sets `removed_at`, but keeps the row.
- **Why:** Files would bloat the database and can't be served by a CDN from there. The remaining row tells "photos were removed" apart from "nobody added a photo". If the job stops halfway, it can continue.
- **Rejected:** Deleting the rows, which loses that distinction.
- **Cost:** A small row per old photo. A file whose upload succeeded but whose row was never saved needs a cleanup rule in the storage.

<a id="db-11"></a>
### DB-11: Payments carry a key chosen by the client

- **Need:** A retried or simultaneous payment request charges once (UC-039, NFR-09).
- **Decision:** The client creates a UUID per payment form and sends it with every retry. It's unique per user. `amount` must be positive.
- **Why:** The app has no orders (a PRD non-goal), so only the client knows whether a request is a retry or a second payment. The unique key also decides between simultaneous requests.
- **Rejected:** One payment per member per round, which would block a legitimate second payment. A `status` column, because a simulated payment is only ever completed.
- **Cost:** A client that creates a new key for a retry would pay twice.
- **Revisit when:** The PRD defines an order (open question 4).

<a id="db-12"></a>
### DB-12: Restaurants are removed softly

- **Need:** The owner can remove a restaurant, but old rounds still refer to it (UC-009, UC-017).
- **Decision:** Set `restaurant.removed_at`. No foreign key cascades, except from a restaurant to its hours and menu.
- **Why:** Deleting the row would break past options, votes and winners.
- **Rejected:** Deleting it and keeping only the copied name. Votes could then no longer reference it.
- **Cost:** Every query for the current list must filter `removed_at IS NULL`.

<a id="db-13"></a>
### DB-13: Index only what the stories query

- **Need:** Votes stay fast as volume grows (NFR-01, NFR-04).
- **Decision:** Each index in the schema names its query. These foreign keys have **no** index: `lunch_group.owner_id`, `lunch_round.winner_restaurant_id`, `round_option.restaurant_id`, `vote.user_id`, `notification.user_id`, `photo.user_id` and `payment.round_id`.
- **Why:** No story searches by them, and their parents (users, restaurants, rounds) are never deleted, so an index would only slow down writes.
- **Rejected:** An index on every foreign key by default.
- **Cost:** Deleting a user would scan these tables.
- **Notifications of one user** (UC-030) are found through the user's groups and their rounds of the last week, so they need no index on `notification.user_id`.
- **Revisit when:** Account deletion is added, or users can look at older notifications.

<a id="db-14"></a>
### DB-14: No partitioning or sharding yet

- **Need:** 1,000,000 users, about 300,000 active at noon (NFR-03), and large groups that don't affect small ones (UC-007).
- **Decision:** Ordinary tables. At one vote per active user, `vote` grows by about 300,000 rows a day, or roughly 80 million per year of working days.
- **Why:** Every query on `vote` starts with `round_id`, so its index lookup reads one round regardless of table size. PostgreSQL handles this volume in one table.
- **Rejected:** Sharding by group now. It would complicate every query and foreign key before a measurement shows the need.
- **Cost:** `vote` has no `group_id`. Sharding by group later means adding it and filling it from `lunch_round`.
- **Revisit when:** Write load exceeds one primary server (release R3). Losing no votes with a failed disk (NFR-05) needs a synchronous replica, not a different schema.

## Schema

```sql
-- Exists (UC-001). Emails are stored in lower case by the application.
CREATE TABLE app_user (
    id            BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    name          VARCHAR(100) NOT NULL,
    email         VARCHAR(191) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_app_user_email UNIQUE (email)
);

CREATE TABLE lunch_group (
    id          BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    owner_id    BIGINT       NOT NULL,
    time_zone   VARCHAR(50)  NOT NULL,  -- IANA name, e.g. Asia/Kolkata
    invite_code VARCHAR(32),            -- null until the owner asks for an invite
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_lunch_group_invite_code UNIQUE (invite_code),
    CONSTRAINT fk_lunch_group_owner FOREIGN KEY (owner_id) REFERENCES app_user (id)
);

CREATE TABLE membership (
    group_id   BIGINT      NOT NULL,
    user_id    BIGINT      NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,  -- joined at
    updated_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (group_id, user_id),  -- is a member?; members of a group, in batches
    CONSTRAINT fk_membership_group FOREIGN KEY (group_id) REFERENCES lunch_group (id),
    CONSTRAINT fk_membership_user FOREIGN KEY (user_id) REFERENCES app_user (id)
);
CREATE INDEX ix_membership_user ON membership (user_id);  -- "My groups"

CREATE TABLE restaurant (
    id         BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    group_id   BIGINT       NOT NULL,
    name       VARCHAR(100) NOT NULL,
    cuisine    VARCHAR(50),              -- null = not entered
    rating     NUMERIC(2, 1),            -- null = not rated
    removed_at TIMESTAMPTZ,              -- null = on the list
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_restaurant_rating CHECK (rating BETWEEN 0 AND 5),
    CONSTRAINT fk_restaurant_group FOREIGN KEY (group_id) REFERENCES lunch_group (id)
);
CREATE INDEX ix_restaurant_group ON restaurant (group_id);  -- a group's list

-- Two rows for one day = open twice, e.g. lunch and dinner.
CREATE TABLE opening_hours (
    restaurant_id BIGINT   NOT NULL,
    day_of_week   SMALLINT NOT NULL,  -- 1 = Monday … 7 = Sunday
    opens_at      TIME     NOT NULL,
    closes_at     TIME     NOT NULL,  -- earlier than opens_at = after midnight
    PRIMARY KEY (restaurant_id, day_of_week, opens_at),
    CONSTRAINT ck_opening_hours_day CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT fk_opening_hours_restaurant FOREIGN KEY (restaurant_id) REFERENCES restaurant (id) ON DELETE CASCADE
);

CREATE TABLE menu_item (
    restaurant_id BIGINT       NOT NULL,
    position      INTEGER      NOT NULL,  -- order on the menu
    name          VARCHAR(100) NOT NULL,
    PRIMARY KEY (restaurant_id, position),
    CONSTRAINT fk_menu_item_restaurant FOREIGN KEY (restaurant_id) REFERENCES restaurant (id) ON DELETE CASCADE
);

CREATE TABLE lunch_round (
    id                      BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    group_id                BIGINT      NOT NULL,
    round_date              DATE        NOT NULL,  -- in the group's time zone
    title                   VARCHAR(100),          -- null = no title
    closes_at               TIMESTAMPTZ NOT NULL,
    status                  VARCHAR(20) NOT NULL,
    closed_at               TIMESTAMPTZ,           -- null = still open
    winner_restaurant_id    BIGINT,                -- null = open, or "No decision today"
    notifications_queued_at TIMESTAMPTZ,           -- null = notification rows not all created
    created_at              TIMESTAMPTZ NOT NULL,
    updated_at              TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_lunch_round_group_date UNIQUE (group_id, round_date),  -- also serves round history
    CONSTRAINT ck_lunch_round_status CHECK (status IN ('OPEN', 'CLOSED')),
    CONSTRAINT ck_lunch_round_closed CHECK (
        (status = 'OPEN' AND closed_at IS NULL AND winner_restaurant_id IS NULL AND notifications_queued_at IS NULL)
        OR (status = 'CLOSED' AND closed_at IS NOT NULL)),
    CONSTRAINT fk_lunch_round_group FOREIGN KEY (group_id) REFERENCES lunch_group (id),
    CONSTRAINT fk_lunch_round_winner FOREIGN KEY (winner_restaurant_id) REFERENCES restaurant (id)
);
-- Rounds that are due to close
CREATE INDEX ix_lunch_round_due ON lunch_round (closes_at) WHERE status = 'OPEN';
-- Closed rounds whose members still have to be notified
CREATE INDEX ix_lunch_round_unqueued ON lunch_round (closed_at) WHERE status = 'CLOSED' AND notifications_queued_at IS NULL;

CREATE TABLE round_option (
    round_id        BIGINT       NOT NULL,
    restaurant_id   BIGINT       NOT NULL,
    restaurant_name VARCHAR(100) NOT NULL,  -- as it was when the round opened
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (round_id, restaurant_id),
    CONSTRAINT fk_round_option_round FOREIGN KEY (round_id) REFERENCES lunch_round (id),
    CONSTRAINT fk_round_option_restaurant FOREIGN KEY (restaurant_id) REFERENCES restaurant (id)
);

CREATE TABLE vote (
    round_id      BIGINT      NOT NULL,
    user_id       BIGINT      NOT NULL,
    restaurant_id BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    updated_at    TIMESTAMPTZ NOT NULL,  -- when the choice last changed
    PRIMARY KEY (round_id, user_id),
    CONSTRAINT fk_vote_option FOREIGN KEY (round_id, restaurant_id) REFERENCES round_option (round_id, restaurant_id),
    CONSTRAINT fk_vote_user FOREIGN KEY (user_id) REFERENCES app_user (id)
);
CREATE INDEX ix_vote_round_restaurant ON vote (round_id, restaurant_id);  -- live counts and the winner

CREATE TABLE notification (
    round_id        BIGINT      NOT NULL,
    user_id         BIGINT      NOT NULL,
    status          VARCHAR(20) NOT NULL,
    attempts        INTEGER     NOT NULL,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    last_error      TEXT,                  -- null = no failed attempt
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (round_id, user_id),
    CONSTRAINT ck_notification_status CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    CONSTRAINT ck_notification_attempts CHECK (attempts >= 0),
    CONSTRAINT fk_notification_round FOREIGN KEY (round_id) REFERENCES lunch_round (id),
    CONSTRAINT fk_notification_user FOREIGN KEY (user_id) REFERENCES app_user (id)
);
-- The next messages to send
CREATE INDEX ix_notification_pending ON notification (next_attempt_at) WHERE status = 'PENDING';

CREATE TABLE photo (
    id           BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    round_id     BIGINT      NOT NULL,
    user_id      BIGINT      NOT NULL,
    object_key   TEXT,                   -- null once removed
    preview_key  TEXT,                   -- null once removed
    content_type VARCHAR(20) NOT NULL,
    size_bytes   INTEGER     NOT NULL,
    removed_at   TIMESTAMPTZ,            -- null = available
    created_at   TIMESTAMPTZ NOT NULL,
    updated_at   TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_photo_content_type CHECK (content_type IN ('image/jpeg', 'image/png')),
    CONSTRAINT ck_photo_size CHECK (size_bytes BETWEEN 1 AND 10485760),  -- 10 MB
    CONSTRAINT ck_photo_removed CHECK (
        (removed_at IS NULL AND object_key IS NOT NULL AND preview_key IS NOT NULL)
        OR (removed_at IS NOT NULL AND object_key IS NULL AND preview_key IS NULL)),
    CONSTRAINT fk_photo_round FOREIGN KEY (round_id) REFERENCES lunch_round (id),
    CONSTRAINT fk_photo_user FOREIGN KEY (user_id) REFERENCES app_user (id)
);
CREATE INDEX ix_photo_round ON photo (round_id, created_at DESC);              -- a round's feed
CREATE INDEX ix_photo_retention ON photo (created_at) WHERE removed_at IS NULL;  -- the 90-day job

CREATE TABLE payment (
    id              BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    user_id         BIGINT         NOT NULL,
    round_id        BIGINT         NOT NULL,
    idempotency_key UUID           NOT NULL,  -- created by the client, reused on retry
    amount          NUMERIC(12, 2) NOT NULL,
    currency        VARCHAR(3)     NOT NULL,  -- ISO 4217, e.g. INR
    created_at      TIMESTAMPTZ    NOT NULL,
    updated_at      TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uk_payment_user_key UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_payment_amount CHECK (amount > 0),
    CONSTRAINT fk_payment_user FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT fk_payment_round FOREIGN KEY (round_id) REFERENCES lunch_round (id)
);
```

## How the rules are enforced

| Rule | Enforced by |
|---|---|
| UC-001 One account per email, in any letter case | `uk_app_user_email`; the application stores lower case |
| BR-01, BR-04, BR-12 Only the owner opens, closes and edits | Application: compare the user with `lunch_group.owner_id` |
| BR-02 One round per group per day | `uk_lunch_round_group_date` |
| BR-05 One vote per member per round | Primary key of `vote` |
| Only members vote, view and upload | Application: look up `membership` first |
| BR-07 No vote after close | Application: lock and check the round ([DB-08](#db-08)) |
| BR-08 Voters stay hidden | Application: the API returns counts and the user's own vote only |
| BR-09 A vote is for a restaurant offered in that round | `fk_vote_option` |
| BR-11 One notification per member per round | Primary key of `notification` |
| BR-14 Photo type and size | `ck_photo_content_type`, `ck_photo_size`; the application checks before uploading |
| UC-039 A retry never charges twice | `uk_payment_user_key` |

## Use-case coverage

| Use case | Tables | Notes |
|---|---|---|
| UC-001 | `app_user` | Exists |
| UC-002, UC-003 | none | Sessions are in Redis |
| UC-004 | `lunch_group`, `membership` | |
| UC-005 | `lunch_group`, `membership` | `invite_code` |
| UC-006 | `membership`, `lunch_group` | |
| UC-007 | `membership` | [DB-07](#db-07), [DB-09](#db-09), [DB-14](#db-14) |
| UC-008 | `membership`, `lunch_round` | Time left is `closes_at` minus now |
| UC-009 | `restaurant`, `opening_hours`, `menu_item` | |
| UC-010 | `restaurant`, `opening_hours`, `menu_item` | |
| UC-011 | `round_option`, `restaurant` | Voting needs only names, from `round_option` |
| UC-012 | `lunch_round`, `round_option` | |
| UC-013, UC-014 | `lunch_round` | |
| UC-015, UC-018 | `lunch_round`, `vote`, `round_option` | |
| UC-016 | `lunch_round` | [DB-09](#db-09) |
| UC-017 | `lunch_round`, `round_option` | |
| UC-019, UC-020, UC-021 | `vote` | |
| UC-022, UC-024 | `vote`, `lunch_round` | [DB-08](#db-08) |
| UC-023 | `vote` | |
| UC-025, UC-028 | `vote` | Read from the primary database, not the cache |
| UC-026, UC-027, UC-029 | `vote`, `round_option` | Counts only |
| UC-030, UC-031, UC-032 | `notification`, `membership`, `lunch_round` | |
| UC-033, UC-034, UC-036 | `photo` | |
| UC-035 | none | Object storage and CDN |
| UC-037 | `photo` | |
| UC-038, UC-039 | `payment` | |
| UC-040, UC-041, UC-042, UC-043 | none | Rate limits are in Redis |
| UC-044, UC-045, UC-046, UC-047 | none | Health, metrics and tracing |

## Build order

| Order | Table | First use case | Added later |
|---|---|---|---|
| 1 | `app_user` | UC-001 (exists) | |
| 2 | `lunch_group`, `membership` | UC-004 | `invite_code` with UC-005 |
| 3 | `restaurant`, `opening_hours`, `menu_item` | UC-009 | |
| 4 | `lunch_round`, `round_option` | UC-012 | `winner_restaurant_id` with UC-015; `notifications_queued_at` with UC-030 |
| 5 | `vote` | UC-019 | |
| 6 | `notification` | UC-030 | |
| 7 | `photo` | UC-033 | |
| 8 | `payment` | UC-038 | |

**Build notes:**

- `ddl-auto=update` doesn't change an existing `CHECK`. `ck_lunch_round_closed` mentions two columns that arrive later, so it must be replaced by hand (`DROP CONSTRAINT`, `ADD CONSTRAINT`) with UC-015 and UC-030. The columns added later are all nullable, so existing rows are fine.
- The four partial indexes need `@Index(options = "where …")`. If one is missing, a query is slower but no rule is broken.
- `ON DELETE CASCADE` on `opening_hours` and `menu_item` needs `@OnDelete(action = OnDeleteAction.CASCADE)`.
- `vote` and `notification` need native `INSERT … ON CONFLICT` queries. These bypass JPA auditing, so they must set `created_at` and `updated_at` themselves.

## Open questions

| # | Question | Assumed for now | If the answer is different |
|---|---|---|---|
| 1 | Do invites expire, or can the owner revoke one? | One permanent code, which the owner can replace | Add an `invite` table |
| 2 | Ben votes A, then B, and a delayed retry of A arrives last. Which counts? | The last to arrive (A) | Add a client-side sequence number to `vote` and ignore older ones |
| 3 | How long are notifications kept? | Forever | Delete old rounds' rows in batches |
| 4 | What is the "order" in UC-038? | One payment form for a round | Replace the key with a reference to the order |
| 5 | Who enters ratings, menus and hours? | The owner, with the restaurant | Move them to the external service's data |
| 6 | Where does a group's time zone come from? | The owner's browser, when creating the group | Add a setting; the column stays |

## History

- 2026-12-26 · UC-004 to UC-047 implemented; described the cache for live counts and how a user's notifications are found
- 2026-12-25 · First design, covering UC-001 to UC-047
