# Lunch Roulette — Product Requirements Document (PRD)

| Field | Value |
| --- | --- |
| Product | Lunch Roulette |
| Owner | Praveen |
| Status | Draft v0.3 |
| Last updated | 2026-12-18 |
| Related | System Design Roadmap (phases 0–9), AI harness + DevSecOps build plan |

> Purpose of this file: describe **what** Lunch Roulette does and **why**, for users. It does not describe **how** it is built (that lives in the constitution, plans and ADRs). Every requirement has a stable ID so that `requirements.md`, specs, tests and PRs can trace back to it.

---

## 1. Problem

Every day at noon, Sam's team spends about 20 minutes deciding where to eat. Ben says "anything is fine", then rejects every option. Group decisions about lunch are slow, repetitive and frustrating.

## 2. Vision

A group votes on restaurants, the round closes on time, and the app picks the winner. The vote decides **where** the group eats together, not **what** each person eats: once at the restaurant, everyone orders their own dish. The decision takes under 2 minutes instead of 20. The product grows from one office team to a million users, including large fan groups that follow a food creator.

## 3. Users (personas)

| Persona | Who | What they need |
| --- | --- | --- |
| Ben (member) | Office worker, votes daily, often on a train with a weak network | Vote fast, change his mind, never see "vote failed" when it actually counted |
| Sam (group owner) | Created the team's group, manages the restaurant list | Open and close rounds, see the winner, keep the app reliable |
| Food creator (large group owner) | Runs a fan group of up to 200,000 members | Close a vote for a huge group and have everyone notified once |
| Fan (large group member) | Watches live results of the creator's group | Live counts that load fast, wherever they are in the world (e.g. Tokyo) |
| Operator (Sam's team, later) | Runs the system | Know about problems before users complain |

## 4. Goals and non-goals

### Goals
- G1: A group reaches a lunch decision in under 2 minutes.
- G2: Every vote counts exactly once, even with retries and flaky networks.
- G3: The app stays usable at the noon peak as users grow from 10 to 1,000,000.
- G4: One failing part (a slow dependency, a dead server, a bot) does not take the whole app down.

### Non-goals (out of scope)
- Real payment processing with a real payment provider (payments are simulated).
- Native iOS/Android apps (the React web app is mobile-responsive).
- Restaurant discovery from external APIs, recommendations or ML ranking.
- Chat between group members.
- Food ordering and delivery logistics.
- Voting on dishes (e.g. "pizza or biryani") or placing one group food order. Members pick their own dishes at the chosen restaurant. This could be a separate future feature.

## 5. Business rules and user journeys

### 5.1 Business rules

These rules apply to every journey. Each rule has an ID so requirements and tests can refer to it. Rules marked "default" came from open questions (section 11); confirm or change them there.

| ID | Rule |
| --- | --- |
| BR-01 | Only the group owner opens a round. |
| BR-02 | A group has at most one round per day (default). |
| BR-03 | The owner sets the closing time when opening a round. Default: 12:15 in the group's time zone. |
| BR-04 | The owner can close a round early, after confirming. |
| BR-05 | Each member has exactly one vote per round. |
| BR-06 | A member can change their vote any number of times until the round closes. The new choice replaces the old one. |
| BR-07 | After the round closes, nobody can vote or change a vote. The app says "Voting closed" and shows the winner. |
| BR-08 | Members see only the vote count per restaurant, never who voted for what (default). |
| BR-09 | The restaurant with the most votes wins. If two or more are tied, the app picks one at random and shows it as a roulette spin. |
| BR-10 | If nobody voted, the round ends with "No decision today" (default). |
| BR-11 | When a round closes, each member gets exactly one notification with the result. |
| BR-12 | Only the owner adds, edits or removes restaurants (default). |
| BR-13 | Anyone with a valid invite link can join the group. |
| BR-14 | A member can add lunch photos to a round. A photo may be at most 10 MB. Photos are kept for 90 days (default). |
| BR-15 | A member can send a short burst of up to 10 votes; after that, about 1 vote per second. Viewing pages is never limited. |
| BR-16 | Live counts may lag by up to 5 seconds, but members always see their own latest vote immediately. |
| BR-17 | A vote is for a restaurant (the place the group goes to together), never for a dish. Each member orders their own dishes at the winning restaurant. |
| BR-18 | The owner sets up the group's restaurant list once (usually places near the office). The same list is used for every round until the owner changes it. |

### 5.2 User journeys

All names, times and numbers below are examples.

#### What members vote on: Team 42's restaurant list

Sam added four restaurants near the office when he created the group (BR-18). These are the options in every round. Restaurant names are made up for the examples.

| Restaurant (the option) | Cuisine | Rating | Open today | Menu examples (seen under "Menu") |
| --- | --- | --- | --- | --- |
| Mario's Pizzeria | Italian | 4.3 | 11:00–15:00 | Margherita pizza, pasta, garlic bread |
| Sakura Kitchen | Japanese | 4.5 | 12:00–15:00 | Sushi, ramen, fried rice |
| Udupi Krishna Bhavan | South Indian | 4.4 | 07:00–22:00 | Masala dosa, idli, meals thali |
| Punjabi Tadka | North Indian | 4.1 | 12:00–23:00 | Paneer butter masala, dal, roti |

Ben opens "Menu" only to help him choose a place. Voting for Udupi Krishna Bhavan means "let's go to Udupi today". If Udupi wins, Ben orders a dosa, Priya a thali and Sam idli, all at the same restaurant.

#### J1 + J2 — A Monday for Sam's team ("Team 42")

| Time | Who | What happens | What they see |
| --- | --- | --- | --- |
| 09:30 | Sam (owner) | Taps "Start today's round" and keeps the closing time at 12:15. The restaurant list already has Mario's Pizzeria, Sakura Kitchen, Udupi Krishna Bhavan and Punjabi Tadka. | "Round open, closes at 12:15" |
| 09:35 | Sam | Shares the group's invite link in the team chat. | Invite link copied |
| 09:40 | Priya (new joiner) | Opens the link, creates an account and joins Team 42. | "Voting open, closes at 12:15" |
| 11:05 | Ben | Opens the app. He logged in last week, so he does not enter his password again. "My groups" shows Team 42 (voting open, 1 h 10 min left) and Meera's Lunch Club. He taps Team 42. | Restaurant cards: name, cuisine, rating (e.g. 4.3), today's opening hours, a "Menu" button |
| 11:10 | Ben | Taps Mario's Pizzeria. | "Your vote: Mario's Pizzeria". Live counts: Mario's 3, Sakura 2, Punjabi Tadka 1. No voter names. |
| 11:10–12:15 | Ben | Keeps the results screen open. | Counts update by themselves about every second; no refresh needed |
| 11:40 | Ben | Hears Sakura Kitchen has an offer and taps Sakura Kitchen. | "Your vote changed to Sakura Kitchen". Mario's 2, Sakura 3. Ben still has one vote. |
| 12:05 | Ben | On a train with a weak network, switches back to Mario's Pizzeria and, worried, taps 3 times. | Spinner, then "Vote counted: Mario's Pizzeria". His vote is still counted once. |
| 12:15 | App | Closes the round automatically. Final: Mario's 6, Sakura 6, Udupi 2. Mario's and Sakura are tied. | Roulette spin between Mario's and Sakura; it lands on Sakura Kitchen. "Today's lunch: Sakura Kitchen". |
| 12:15 | App | Sends the result to every member. | One notification each: "Today's lunch: Sakura Kitchen" |
| 12:17 | Ben | Tries to change his vote again. | "Voting closed at 12:15. Winner: Sakura Kitchen" |
| 12:30 | The team | Walks to Sakura Kitchen together. Ben orders ramen, Priya sushi, Sam fried rice. The app plays no part in ordering. | — |

Variations:

- Early close: by 11:55 all 10 members have voted. Sam taps "Close now", confirms, and the round ends immediately with the same winner logic and notifications.
- No votes: nobody voted by 12:15. Everyone sees "No decision today". No winner notification is sent; the notification says "No decision today".
- Not a member: someone without the invite link cannot see the group or vote.

#### J3 — Large group (food creator Meera)

| Time | Who | What happens | What they see |
| --- | --- | --- | --- |
| 09:00 | Meera (owner) | Her group "Meera's Lunch Club" has 200,000 fans. She opens a round titled "What should I eat today?", closing at 13:00. | "Round open, closes at 13:00" |
| 09:00–12:30 | Fans | Thousands vote and watch live results. | Counts may be a few seconds old; each fan always sees their own vote immediately |
| 12:30 | Meera | Decides to finish early and taps "Close now". | Immediately: "Round closed. Winner: Nawab's Kitchen. Notifying members..." She does not wait for 200,000 messages. |
| 12:30–12:35 | Fans | Receive the result. | Each fan gets exactly one notification within a few minutes |
| 12:35 | A fan who uninstalled the app | Gets nothing. | Other fans are not delayed by this |

#### J4 — Photos

| Time | Who | What happens | What they see |
| --- | --- | --- | --- |
| 13:30 | Ben | At Sakura Kitchen, takes a photo, opens today's round in Team 42 and taps "Add photo". | Upload progress, then his photo appears in the feed |
| 13:30 | Ben (variation) | Tries a 15 MB photo. | "Photo is too large (max 10 MB)" |
| 13:31 | Team 42 members | Open the feed. | A grid of small previews; tapping one opens the full photo |
| 13:40 | Kenji (fan in Tokyo) | Opens Meera's Lunch Club feed. | Previews appear in about 1 second, even though he is far away |
| After 90 days | App | Removes old photos. | Older rounds show "Photos no longer available" |

#### J5 — A bad day (what users experience)

| Situation | What the attacker or failure does | What real users see |
| --- | --- | --- |
| Bot flood | A script votes for Mario's Pizzeria 10,000 times a second from one account. | The bot gets 10 quick votes through, then "You're voting too fast, please slow down", then about 1 vote a second. It still counts as one vote, so Mario's Pizzeria gains nothing. Ben's votes go through instantly. |
| Restaurant details slow | Menus, ratings and opening hours take too long to load. | Restaurant names and vote buttons appear instantly. Menus and ratings show a grey box: "Details not available right now". Voting works. Details return a few minutes later. |
| A server stops | One of the app's servers goes down at 12:00. | Nothing visible. At most, one click feels slightly slow. |

---

## 6. Functional requirements

Priority: **M** = must, **S** = should, **C** = could. Phase = the roadmap phase in which the requirement is first delivered or hardened.

### 6.1 Accounts and sessions (AUTH)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-AUTH-01 | A user can sign up and log in with email and password. | M | 0 |
| FR-AUTH-02 | A logged-in user stays logged in across requests, regardless of which server handles them. | M | 1 |
| FR-AUTH-03 | A user can log out; the session ends on all servers. | M | 1 |

### 6.2 Groups (GRP)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-GRP-01 | A user can create a group and becomes its owner. | M | 0 |
| FR-GRP-02 | An owner can invite users with a join link or code; users can join with it. | M | 0 |
| FR-GRP-03 | A user can see the list of groups they belong to. | M | 0 |
| FR-GRP-04 | A group supports up to 200,000 members without degrading other groups. | M | 3 |
| FR-GRP-05 | "My groups" shows, for each group, whether today's round is open and how much time is left. | M | 0 |

### 6.3 Restaurants (RST)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-RST-01 | A group owner can add, edit and remove restaurants on the group's list. | M | 0 |
| FR-RST-02 | Members can see each restaurant's name, cuisine, menu, rating and opening hours. | M | 0 |
| FR-RST-03 | If restaurant details are unavailable or slow, the page shows placeholders and voting still works. | M | 8 |

### 6.4 Rounds (RND)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-RND-01 | An owner can open a round with a closing time (default 12:15 in the group's time zone). | M | 0 |
| FR-RND-02 | A round closes automatically at its closing time; the owner can also close it early. | M | 0 |
| FR-RND-03 | On close, the restaurant with the most votes wins; a tie is broken by a random pick among the tied restaurants. | M | 0 |
| FR-RND-04 | Closing a round responds to the owner immediately, even for a 200,000-member group. | M | 5 |
| FR-RND-05 | Members can see past rounds and their winners. | S | 2 |
| FR-RND-06 | Closing a round early asks the owner to confirm first. | M | 0 |
| FR-RND-07 | A round with no votes ends with "No decision today". | M | 0 |

### 6.5 Votes (VOT)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-VOT-01 | A member can vote for one restaurant in an open round. | M | 0 |
| FR-VOT-02 | A member has at most one vote per round. | M | 6 |
| FR-VOT-03 | A member can change their vote until the round closes. | M | 6 |
| FR-VOT-04 | A vote sent after the round closes is rejected with a clear message. | M | 0 |
| FR-VOT-05 | If the same vote is sent more than once (retry, double tap), it counts once and the user sees "vote counted". | M | 6 |
| FR-VOT-06 | A vote that was saved just before close, then retried after close, still shows "vote counted", not an error. | M | 6 |
| FR-VOT-07 | A member always sees their current choice ("Your vote: Mario's Pizzeria") while the round is open. | M | 0 |

### 6.6 Results (RES)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-RES-01 | Members see live vote counts per restaurant, refreshing about every second. | M | 0 |
| FR-RES-02 | Counts shown to others may be up to 5 seconds old. | M | 2 |
| FR-RES-03 | A member always sees their own latest vote immediately after voting. | M | 3 |
| FR-RES-04 | Results show only counts per restaurant, never who voted for what. | M | 0 |

### 6.7 Notifications (NOT)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-NOT-01 | When a round closes, every member is notified of the winner. | M | 5 |
| FR-NOT-02 | Each member receives at most one notification per round, even if parts of the system retry. | M | 6 |
| FR-NOT-03 | Notifications that keep failing (e.g. a device that no longer exists) are set aside for review and do not block others. | M | 5 |

### 6.8 Photos (PHO)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-PHO-01 | A member can upload a lunch photo (JPEG/PNG, up to 10 MB) to a round. | M | 4 |
| FR-PHO-02 | The feed shows small previews; the full photo loads only when tapped. | M | 4 |
| FR-PHO-03 | Photos load quickly for users far from the main servers. | M | 4 |
| FR-PHO-04 | A photo over 10 MB is rejected with a clear message. | M | 4 |
| FR-PHO-05 | Photos older than 90 days are removed; old rounds show "Photos no longer available". | S | 4 |

### 6.9 Payments — simulated (PAY)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-PAY-01 | A member can pay (simulated) for a lunch order. | C | 6 |
| FR-PAY-02 | A retried payment never charges twice. | M (if PAY-01) | 6 |

### 6.10 Abuse protection (ABU)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-ABU-01 | Each user can send at most a short burst of 10 votes, then about 1 vote per second. | M | 7 |
| FR-ABU-02 | Viewing pages and results is not limited by the vote limit. | M | 7 |
| FR-ABU-03 | A user over the limit gets a clear "slow down" message. | M | 7 |
| FR-ABU-04 | A flooding user does not slow down other users' votes. | M | 7 |

### 6.11 Operations (OPS)

| ID | Requirement | Priority | Phase |
| --- | --- | --- | --- |
| FR-OPS-01 | Each service exposes health status used to route traffic away from unhealthy instances. | M | 1 |
| FR-OPS-02 | Operators can see latency, traffic, errors and saturation for every service. | M | 9 |
| FR-OPS-03 | Operators are alerted before users notice slowness or errors. | M | 9 |
| FR-OPS-04 | Operators can follow one slow request across services to find the cause. | M | 9 |

---

## 7. Non-functional requirements

Targets are the "story" targets. In the local lab, containers are deliberately constrained, so measured numbers are compared before/after rather than against absolute values.

| ID | Quality | Target | Phase |
| --- | --- | --- | --- |
| NFR-01 | Vote latency | p99 ≤ 300 ms at the noon peak | 0, then every phase |
| NFR-02 | Results page latency | p99 ≤ 300 ms with 5,000 viewers on one group | 2 |
| NFR-03 | Scale | 10 → 10,000 → 1,000,000 users; ~300,000 active at noon | 1–3 |
| NFR-04 | Write throughput | Votes do not slow down as write volume grows | 3 |
| NFR-05 | Durability | Losing one database disk loses no votes | 3 |
| NFR-06 | Availability | Losing one app server causes no user-visible errors | 1 |
| NFR-07 | Global latency | Photo feed loads in about 1 s from Tokyo | 4 |
| NFR-08 | Round close | Close returns in < 200 ms; 200,000 notifications sent within 5 minutes | 5 |
| NFR-09 | Correctness | Duplicate votes = 0; duplicate notifications = 0; double charges = 0 | 6 |
| NFR-10 | Isolation | A slow dependency does not raise vote p99 above target | 8 |
| NFR-11 | Observability | Problems are detected within 5 minutes, before user reports | 9 |
| NFR-12 | Security | No known critical/high vulnerabilities in code, libraries or images at release; secrets never in Git | All |

## 8. Success metrics

| Metric | Target |
| --- | --- |
| Time from round open to decision | < 2 minutes (from ~20) |
| Vote success rate (as seen by users) | ≥ 99.9% |
| Duplicate votes / notifications / charges | 0 |
| Groups using the app on a weekday | Grows every release |
| Incidents found by users before alerts | 0 after Phase 9 |

## 9. Release plan

Each release maps to a System Design Roadmap phase. A release ships only when its requirements pass their acceptance tests.

| Release | Phase | Story trigger | Requirements delivered or hardened |
| --- | --- | --- | --- |
| R0 MVP | 0 | 10 colleagues | AUTH-01, GRP-01..03, GRP-05, RST-01..02, RND-01..03, RND-06..07, VOT-01, VOT-04, VOT-07, RES-01, RES-04 |
| R1 Scale out | 1 | 10,000 users at noon | AUTH-02..03, OPS-01, NFR-06 |
| R2 Fast data | 2 | Database overloaded | RES-02, RND-05, NFR-02 |
| R3 Beyond one DB | 3 | 1M users, disk failure | GRP-04, RES-03, NFR-04..05 |
| R4 Photos and global | 4 | Photos, Tokyo users | PHO-01..05, NFR-07 |
| R5 Async | 5 | 200,000-member group | RND-04, NOT-01, NOT-03, NFR-08 |
| R6 Exactly once | 6 | Train tunnels, retries | VOT-02..03, VOT-05..06, NOT-02, PAY-01..02, NFR-09 |
| R7 Abuse | 7 | Bot flood | ABU-01..04 |
| R8 Resilience | 8 | Slow restaurant service | RST-03, NFR-10 |
| R9 Observability | 9 | Users report first | OPS-02..04, NFR-11 |

## 10. Assumptions and constraints

- Web app (React) used mostly on phones; responsive layout required.
- Backend in Java with Spring Boot 4.2; built and deployed through the CI/CD and GitOps pipeline described in the build plan.
- Development and all environments run locally (Mac with Apple silicon, 24 GB RAM); images must support linux/arm64.
- Notifications are simulated (no real push provider) until a later decision.
- Time is per group's time zone; default closing time 12:15.

## 11. Open questions

Each default is already written as a business rule in section 5.1. Changing a default means changing that rule and the requirements linked to it.

| # | Question | Default until decided | Rule |
| --- | --- | --- | --- |
| Q1 | Are votes anonymous, or can members see who voted for what? | Counts only, voters hidden | BR-08 |
| Q2 | Who can add restaurants: only the owner, or any member? | Owner only | BR-12 |
| Q3 | Can a group have more than one round per day? | One round per day | BR-02 |
| Q4 | How long are photos kept? | 90 days | BR-14 |
| Q5 | What happens if nobody votes? | "No decision today" | BR-10 |
| Q6 | Is the tie-break random pick shown as an animation ("spin")? | Yes, simple spin | BR-09 |

## 12. Glossary

| Term | Meaning |
| --- | --- |
| Group | People who decide lunch together |
| Round | One lunch decision with an opening and closing time |
| Restaurant (option) | A place to eat on the group's list; the only thing members vote on |
| Menu | The dishes a restaurant serves; shown for information, not voted on |
| Vote | A member's single choice of restaurant in a round |
| Owner | The member who created and manages a group |
| Winner | The restaurant where the group eats, chosen when a round closes |
| Feed | The list of lunch photos in a group |

---

## Appendix A — How to derive `requirements.md` from this PRD

1. Take one release from section 9 (start with R0).
2. For each requirement ID in that release, write one entry in `requirements.md` with:
   - the same ID (e.g. `FR-VOT-01`) and a link back to this PRD;
   - acceptance criteria in Given / When / Then form, including at least one failure case;
   - the related NFR targets and business rules (BR-xx);
   - examples taken from the journeys in section 5.2 (same names, times and numbers);
   - status (`Draft`, `Approved`, `Done`, `Superseded by ...`).
3. Do not add behaviour that is not in this PRD. If something is missing, add it to this PRD first (with a new ID and a changelog line), then regenerate.
4. Keep open questions (section 11) visible: if a requirement depends on one, mark it `Blocked by Q#` or use the stated default.

Example prompt for a coding agent:

```text
Read PRD.md. Generate requirements.md for release R0 only.
For every requirement ID listed for R0 in section 9, write acceptance criteria
in Given/When/Then form (at least one happy path and one failure case),
link the relevant NFR and BR IDs, reuse the names and times from the section 5.2 journeys,
and set status to Draft.
Do not invent requirements; list anything unclear under "Questions for the PRD".
```

## Changelog

| Date | Version | Change |
| --- | --- | --- |
| 2026-12-18 | 0.1 | First draft from the System Design Roadmap and build plan |
| 2026-12-18 | 0.2 | Added business rules (BR-01..16) and detailed timed journeys J1–J5; added FR-GRP-05, FR-RND-06..07, FR-VOT-07, FR-RES-04, FR-PHO-04..05; linked open questions to rules |
| 2026-12-18 | 0.3 | Clarified that votes are for restaurants, not dishes (BR-17, BR-18, vision, non-goals, glossary); added Team 42's restaurant list example; renamed example restaurants so names no longer sound like dishes |
