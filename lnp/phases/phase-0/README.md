# Phase 0: how much can one small server do?

That is the only question of this phase. You will end with one sentence:

> "With half a CPU, my app handles **X** requests per second. Above that it gets slow, because **Y** is full."

Every later phase tries to make X larger. Without this number, you can't know whether a change helped.

It takes about 30 minutes. Go from top to bottom.

## What is being tested

Five requests: what a member does at lunch time.

| Name in the table | Request | What the user does |
|---|---|---|
| `POST login` | `POST /api/auth/login` | Logs in |
| `groups` | `GET /api/groups` | Opens "My groups" |
| `restaurants` | `GET /api/rounds/{id}/restaurants` | Looks at the restaurants of today's round |
| `vote` | `PUT /api/rounds/{id}/vote` | Votes for one of them, chosen at random |
| `results` | `GET /api/rounds/{id}` | Looks at the live counts |

Not tested yet: signing up, creating groups, [inviting and joining](#how-the-users-got-into-their-groups), closing rounds, photos, payments and notifications.

Two tests send these requests in different ways:

| | `run journey` | `run capacity` |
|---|---|---|
| You choose | **How many users** | **How many requests per second** |
| Default | 10 users, for 2 minutes | 20 per second, then 40, 60, ... up to 400 |
| Order | Each user logs in once. Then again and again: groups, restaurants, vote, and results 10 times, one second apart | Random: 80% results, 10% restaurants, 5% groups, 5% vote |
| Logging in | Is measured | Happens before the test, for 100 users |

Results are 80% because people vote once, but keep looking at the counts.

## The complete journey of one user

This is what `run journey` does for `user1@lnp.test`, from start to end. The [next section](#the-five-requests-with-examples) shows each request in full.

| Time | What the user does | Request | Answer |
|---|---|---|---|
| 0 s | Logs in, **once** | `POST /api/auth/login`<br>`{"email": "user1@lnp.test", ...}` | `200`, the `SESSION` cookie and the `X-XSRF-TOKEN` |
| then | Opens "My groups" | `GET /api/groups` | `200`, "Group 1", with open round 1 |
| then | Looks at the restaurants | `GET /api/rounds/1/restaurants` | `200`, restaurants 1 to 20 |
| then | Votes for a random one, for example 7 | `PUT /api/rounds/1/vote`<br>`{"restaurantId": 7}` | `200`, "Restaurant 7" |
| 1 s later | Looks at the results | `GET /api/rounds/1` | `200`, `"myVote": 7`, restaurant 7 has 1 vote |
| every second | Looks again, 10 times in total | `GET /api/rounds/1` | `200`, the same, unless somebody else votes |
| after about 10 s | **Starts again at "My groups"**, without logging in | `GET /api/groups`, ... | The new vote, for example for 12, **replaces** the one for 7 |

This goes on until the two minutes are over. The round is still open then, so **the journey never reaches a winner**. See [How the winner is chosen](#how-the-winner-is-chosen).

Good to know:

- **All ten users do this at the same time.** They start one second apart, not all at once.
- **Each of the ten is in another group:** user 1 in group 1, user 2 in group 2, and so on. So you see at most one vote per round. From 101 users on, some share a group.
- **A user votes about 11 times in two minutes, but has only one vote.** Real people vote once or twice. The test repeats it to get enough measurements.
- **There may be a vote before the journey starts.** The warm-up before each test sends the same kinds of requests, votes too, but does not measure them.
- **Only the results have a waiting time.** Groups, restaurants and vote follow each other at once, although a real person would read first.

### How the users got into their groups

Only members of a group can vote in its rounds. In the real app, you become a member by invitation:

1. The owner gets a code with `POST /api/groups/1/invite`, and shares it as a link.
2. The invited user logs in, and joins with `POST /api/invites/{code}/join`.
3. The app saves one row in the table `membership`: "this user is in this group".

**The test skips the invitation.** `seed` writes the `membership` rows directly, as if everybody had joined before. It deals the 1000 users out over the 100 groups like cards, 10 per group:

| Group | Members | Owner |
|---|---|---|
| 1 | Users 1, 101, 201, ... 901 | User 1 |
| 2 | Users 2, 102, 202, ... 902 | User 2 |

**The membership is still checked**, as in real life: `restaurants`, `vote` and `results` look for that row in every request. If user 1 votes in the round of group 2, the answer is `404`.

**Why skip it?** People join a group once, but vote and look at results every day. So joining is a very small part of the load at lunch time.

## The five requests, with examples

The examples are real answers from the test app, for `user1@lnp.test`, who is in group 1. `...` marks what was cut out. Your IDs are the same after `seed`, but tokens and dates differ.

**How the app knows who is asking:** the answer to the login contains a cookie, `SESSION`. It is sent along with every later request. The app looks it up in Redis each time. Without it, the other four requests answer `401`.

### 1. `POST login`: log in

**What it does:** finds the user by email, checks the password, and stores a new session in Redis.

```http
POST /api/auth/login
Content-Type: application/json

{"email": "user1@lnp.test", "password": "lnp-password"}
```

Answer: `200`, who you are, and two values to send later:

```http
Set-Cookie: SESSION=NDI1YjZh...
X-XSRF-TOKEN: de459943-2363-42cd-bccd-0f4c3858469f

{"id": 1, "name": "User 1", "email": "user1@lnp.test"}
```

`X-XSRF-TOKEN` is needed for voting. It proves that the vote comes from our own page, and not from another website that the user has open.

**If it goes wrong:** `401`, "Invalid email or password".

**Work for the server:** a lot of CPU, for checking the password.

### 2. `groups`: my groups

**What it does:** lists the groups you are in, each with its open round. This is where the page gets the round's ID, which the next three requests need.

```http
GET /api/groups
```

Answer: `200`

```json
[
  {
    "id": 1,
    "name": "Group 1",
    "timeZone": "UTC",
    "owner": true,
    "openRound": {"id": 1, "closesAt": "2027-01-03T05:52:16.902214Z"}
  }
]
```

`owner` says whether you own the group. `openRound` is `null` if there is no open round.

**Work for the server:** one database query.

### 3. `restaurants`: what can I choose from?

**What it does:** shows the details of every restaurant in the round, so that you can decide.

```http
GET /api/rounds/1/restaurants
```

Answer: `200`, a list of 20 restaurants. This is the first one:

```json
[
  {
    "id": 1,
    "name": "Restaurant 1",
    "cuisine": "Cuisine 1",
    "rating": 1.5,
    "openToday": [{"opensAt": "11:00", "closesAt": "22:00"}],
    "openingHours": [{"dayOfWeek": 1, "opensAt": "11:00", "closesAt": "22:00"}, ...],
    "menu": ["Dish 0", "Dish 1", "Dish 2", "Dish 3", "Dish 4"]
  },
  ...
]
```

**If it goes wrong:** `503`, "Details not available right now". The app reads details for only 4 requests at the same time, and gives up on a database query after one second. This is on purpose: slow details must not block voting. **Under high load, these `503`s count in `error_percent`.**

**Work for the server:** the largest answer of the five, about 11 KB. It needs restaurants, opening hours and menus from the database.

### 4. `vote`: choose one

**What it does:** saves your vote. You have one vote per round, so voting again replaces the old one.

```http
PUT /api/rounds/1/vote
Content-Type: application/json
X-XSRF-TOKEN: de459943-2363-42cd-bccd-0f4c3858469f

{"restaurantId": 7}
```

Answer: `200`, what you voted for:

```json
{"restaurantId": 7, "name": "Restaurant 7"}
```

**If it goes wrong:**

| Status | Why |
|---|---|
| `400` | The restaurant is not in this round |
| `403` | `X-XSRF-TOKEN` is missing or wrong |
| `404` | The round doesn't exist, or you are not in its group |
| `409` | Voting is closed |
| `429` | You vote too fast: more than 10 at once, and then more than one per second |

**Work for the server:** the only one of the five that writes to PostgreSQL. It first asks Redis whether you vote too fast.

### 5. `results`: who is winning?

**What it does:** shows the round with the number of votes for each restaurant. The page asks for it again and again, so that the counts look live.

```http
GET /api/rounds/1
```

Answer: `200`. This one was requested right after the vote above:

```json
{
  "id": 1,
  "groupId": 1,
  "groupName": "Group 1",
  "owner": true,
  "timeZone": "UTC",
  "title": null,
  "date": "2026-12-27",
  "status": "OPEN",
  "closesAt": "2027-01-03T05:52:16.902214Z",
  "closedAt": null,
  "options": [
    {"restaurantId": 1, "name": "Restaurant 1", "votes": 0},
    ...,
    {"restaurantId": 7, "name": "Restaurant 7", "votes": 0},
    ...
  ],
  "myVote": 7,
  "winner": null,
  "tied": []
}
```

`myVote` is the ID of the restaurant you voted for, not a number of votes. It is `null` if you have not voted. `winner` stays `null` until the round is closed. `tied` is explained in [How the winner is chosen](#how-the-winner-is-chosen).

**Why does restaurant 7 have 0 votes, although `myVote` is 7?** That is not a bug. The app counts the votes of a round at most once per second, and gives everybody the same count from memory. So the counts can be one second old. Your own vote is always read fresh.

**If it goes wrong:** `404`, if the round doesn't exist or you are not in its group.

**Work for the server:** two small queries per request, plus the counting once per second for each round. This matters most for your result, because 80% of the requests in `run capacity` are this one.

### How the winner is chosen

**Not part of the tests:** both of them only use open rounds, so `winner` is always `null` there. Phase 0 asks how fast the app is, not who wins. The votes are random anyway.

`seed` lets the open rounds close after 7 days, so that none closes during a test. Votes would then answer `409` and count as errors, although the app is not too slow.

But the test app is the real app. When the time of a round is up, this happens:

1. A job looks every second for rounds whose `closesAt` has passed.
2. It locks the round, so that no more votes get in, and counts the votes.
3. It chooses the winner:

   | Votes | `winner` | `tied` |
   |---|---|---|
   | One restaurant has the most | That restaurant | `[]` |
   | Several have the most | One of them, drawn at random | The IDs of all of them |
   | Nobody voted | `null`, "No decision today" | `[]` |

4. It saves the round as `CLOSED`. Another job then notifies every member: "Today's lunch: Restaurant 4".

**See it yourself, without waiting:** `seed` also creates 5 closed rounds per group. For group 1, one of them is round 101:

```http
GET /api/rounds/101
```

```json
{
  "id": 101,
  "status": "CLOSED",
  "closedAt": "2026-12-26T05:52:16.902214Z",
  "options": [
    ...,
    {"restaurantId": 3, "name": "Restaurant 3", "votes": 2},
    {"restaurantId": 4, "name": "Restaurant 4", "votes": 2},
    ...
  ],
  "myVote": 8,
  "winner": {"restaurantId": 4, "name": "Restaurant 4"},
  "tied": [3, 4],
  ...
}
```

Restaurants 3 and 4 both had 2 votes, and 4 was drawn. `user1` had voted for 8 and lost. Your numbers will differ, because `seed` creates these votes at random.

The owner of a group can also close its round early, with `POST /api/rounds/1/close`. Don't do that between tests: the members then have no open round. If you did, run `seed` again.

## Before you start

Stop the dev app, because it uses the same CPUs. Your data stays.

```bash
docker compose --profile full stop
```

## Step 1: start the app

```bash
python lnp/lnp.py up
```

**What it does:** starts a second copy of the app with its own empty database, and allows it only half a CPU.

**You should see:** `Ready. API: http://127.0.0.1:18080`, after a minute or two.

## Step 2: add test data

```bash
python lnp/lnp.py seed
```

**What it does:** the new database is empty, so nobody could log in or vote. This **deletes everything in the test database** and adds 1000 users, 100 groups, 2000 restaurants, one open round per group, and 5000 old votes.

**You should see:** a line with these numbers.

**When to run it again:** not before every test. Only when

- you ran `down --volumes`, which deletes the test database
- you changed something under `[data]` in `phase.toml`
- a week has passed, because the open rounds close then

## Step 3: ten normal users

```bash
python lnp/lnp.py run journey
```

**What it does:** ten users log in, vote, and look at the results every second, for two minutes. This load is light on purpose.

**Why:** first see how fast the app is when it is *not* busy. Otherwise you don't know what "slow" means.

**Look at** the table, one line per kind of request:

| Column | Question to ask |
|---|---|
| `p50_ms` | How long does a typical request take? |
| `p99_ms` | How long do the slowest 1 in 100 take? |
| `error_percent` | Is it 0? If not, stop and find out why: something is broken, not slow |

### What p50 and p99 mean

`ms` is milliseconds: 1000 ms is one second. `p` is short for *percentile*.

Imagine that 100 people vote. Write down how long each one waited, and sort the times from fastest to slowest:

| Place in the line | Waited |
|---|---|
| 1st, the fastest | 5 ms |
| ... | ... |
| **50th** | **9 ms** |
| ... | ... |
| 98th | 300 ms |
| **99th** | **451 ms** |
| 100th, the slowest | 900 ms |

- **p50 = 9 ms**: 50 of the 100 people waited 9 ms or less. This is the *typical* user.
- **p99 = 451 ms**: 99 of the 100 people waited 451 ms or less. Only 1 waited longer. This is the *unlucky* user.
- `p95_ms` works the same way, for 95 of 100.

**Why not just the average?** It hides the unlucky users. If 98 people wait 10 ms and 2 people wait 5000 ms, the average is about 110 ms, which looks fine. The p99 is 5000 ms, and shows the problem. With a million requests a day, 1 in 100 is still 10,000 slow ones.

**How to read the two together:**

| p50 | p99 | Meaning |
|---|---|---|
| Low, 9 ms | Low, 90 ms | Healthy |
| Low, 9 ms | High, 2000 ms | Most users are fine, a few wait long. Often the first sign that a limit is near |
| High, 1300 ms | High, 3000 ms | Everybody waits. The app is past its limit |

**You will probably notice:** `POST login` is much slower than the rest. That is no fault. Checking a password is slow on purpose, so that nobody can try millions of them.

### More users

```bash
python lnp/lnp.py run journey --set journey.users=50 --label 50-users
```

- Each user sends about one request per second, so 50 users are about 50 requests per second.
- `seed` creates 1000 users, so 1000 is the most you can use here. For more, change `users` under `[data]` in `phase.toml`, and run `seed` again.

## Step 4: raise the load until it breaks

```bash
python lnp/lnp.py run capacity
```

**What it does:** sends 20 requests per second for 45 seconds, then 40, then 60, and so on. It stops by itself when the app is too slow (p99 over one second) or more than 1% of the requests fail.

**Look at** the last two lines of the table: the last good one and the first bad one. This is a real result, with larger steps:

| target_rps | p50_ms | p99_ms | error_percent | app_cpu_percent | postgres_cpu_percent |
|---|---|---|---|---|---|
| 90 | 9 | 451 | 0 | 85 | 12 |
| 120 | 1307 | 3008 | 1.22 | **104** | 18 |

Read it like this:

1. **Where did it break?** Between 90 and 120. So X is 90.
2. **What was full?** The app's CPU, at about 100%. PostgreSQL was nearly idle at 18%. So Y is the app's CPU.
3. **What would help?** More CPU for the app. **What would not?** A faster database, because nobody is waiting for it.

These three questions are the whole method. You will ask them in every phase.

### Change the load

All of it can be changed, in `phase.toml` under `[capacity]` or once with `--set`:

| Setting | Default | Meaning |
|---|---|---|
| `start_rps` | 20 | Requests per second in the first round |
| `step_rps` | 20 | How many more in each round |
| `max_rps` | 400 | Stop here, even if nothing broke |
| `step_seconds` | 45 | Length of a round |
| `users` | 100 | How many accounts the requests are spread over. **More users here do not mean more load** |
| `[capacity.mix]` | 80, 10, 5, 5 | Share of each request |

For example, start at 60 and go up in small steps, to find the ceiling more exactly:

```bash
python lnp/lnp.py run capacity --set capacity.start_rps=60 --set capacity.step_rps=10 --label small-steps
```

## Where the results are

Every run prints its table, and saves it in a new folder: `lnp/results/<date>-<time>-phase-0-<test>-<label>`.

| File | What |
|---|---|
| `summary.md` | The same table as on the screen |
| `summary.json` | The table, and all settings of the run |
| `report/index.html` | JMeter's report with charts, only for `journey`. Open it in the browser |
| `*.jtl` | JMeter's raw data: one line per request. `capacity` has one file per round, such as `90-rps.jtl` |
| `*.log` | JMeter's log, for when something went wrong |

To get JMeter's report for one round of `capacity`, put the name of your folder in twice:

```bash
python lnp/lnp.py compose run --rm --no-deps jmeter -g FOLDER/60-rps.jtl -o FOLDER/60-report
```

Then open `lnp/results/FOLDER/60-report/index.html`.

## Step 5: change one thing, and test again

You think that the CPU is the limit. Prove it: double the CPU and change nothing else.

```bash
python lnp/lnp.py up --set stack.APP_CPUS=1
python lnp/lnp.py run capacity --label 1-cpu
python lnp/lnp.py results
```

**What each command does:**

1. `up --set stack.APP_CPUS=1` replaces the app with one that may use a whole CPU instead of half. The database and its data stay. `phase.toml` is not changed, so a plain `up` goes back to half a CPU.
2. `run capacity --label 1-cpu` is the same test as in step 4. The label is only a name: it is added to the result folder, so that you recognize the run later.
3. `results` runs no test. It lists all runs so far, one per line, so that you can compare half a CPU with one:

```
| run                                    | app_cpus | outcome                   |
| 20261227-104223-phase-0-capacity       | 0.5      | 90 req/s at p99 451 ms    |
| 20261227-113000-phase-0-capacity-1-cpu | 1        | your new number           |
```

**Look at:** did X grow? If yes, you were right. What is full now?

No `seed` here, because the data did not change.

## Step 6: write it down

Open [ADR.md](ADR.md) and fill in the table and the sentences. ADR means *architecture decision record*: one page that says what you measured, what you decided and why. Fill it in **after** the tests, once per phase. Interviewers ask exactly this: "Why did you add that?"

A filled-in line looks like this:

| Run | App CPU | Ceiling, req/s | p50 | p99 | Limited by |
|---|---|---|---|---|---|
| Baseline | 0.5 | 90 | 9 ms | 451 ms | App CPU |

And a decision: *"The app's CPU is the limit and PostgreSQL is idle. So I will give the app more CPU or more servers, and not touch the database yet."*

## Step 7: stop

```bash
python lnp/lnp.py down
docker compose --profile full start
```

The first command stops the test app and keeps its data. The second starts your dev app again.

## The settings file, phase.toml

[phase.toml](phase.toml) is a list of the numbers that the commands use. You don't run it. **For the first round, don't change anything in it.**

| Section | Used by | Example |
|---|---|---|
| `[stack]` | `up` | How much CPU the app gets |
| `[data]` | `seed` | How many users to create |
| `[warmup]` | `run` | Load before the test, not measured, because Java is slow at first |
| `[journey]` | `run journey` | How many normal users |
| `[capacity]` | `run capacity` | First rate, and how much to add each time |
| `[limits]` | `run capacity` | When to call it "broken" |

`timeout_ms` under `[limits]` and the shares under `[capacity.mix]` are used by both tests, the mix because of the warm-up.

To try a number only once, leave the file alone and use `--set`, as in step 5.

### After you change something

**Do I have to run the test again?** Yes. Saving the file changes nothing by itself, and old results stay as they were. Which commands come before the test depends on the section:

| You changed | Run this |
|---|---|
| `[journey]` | `run journey` |
| `[capacity]` or `[limits]` | `run capacity` |
| `[warmup]` or `[capacity.mix]` | The test you want to compare, `run journey` or `run capacity` |
| `[stack]` | `up`, then the test |
| `[data]` | `seed`, then the test |

For example, after changing `users` under `[data]`:

```bash
python lnp/lnp.py seed
python lnp/lnp.py run journey
```

**Do I have to clean the database?** Only after changing `[data]`, and in the other cases listed in [step 2](#step-2-add-test-data). Not between normal runs: a user who votes again replaces the old vote, so the tests don't fill the database with votes.

### Clean the database

None of these commands touches your dev database.

**Fresh test data, which is what you normally want.** `seed` deletes the old data and adds new data, so you don't have to clean anything first. The app must be running:

```bash
python lnp/lnp.py seed
```

**Delete everything and start from zero**, for example if the test database is broken. This also deletes the other stored data of the test stack, such as the sessions and photos. Your files in `lnp/results` stay:

```bash
python lnp/lnp.py down --volumes
python lnp/lnp.py up
python lnp/lnp.py seed
```

After `down --volumes` the database is empty, so the tests don't work until you have run `up` and `seed`.

## Done when

- [ ] You can say the sentence at the top with your own X and Y.
- [ ] ADR.md is filled in.
- [ ] You can explain the difference: **latency** is how long one request takes, **throughput** is how many are done per second.

Next: [phase 0b](../phase-0b-layers/README.md), which is still a draft.
