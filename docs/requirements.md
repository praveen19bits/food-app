# Lunch Roulette Requirements

Derived from [PRD.md](PRD.md). Each use case traces to one or more functional requirement IDs (`FR-*`), business rules (`BR-*`) and non-functional requirements (`NFR-*`) from that document.

Scope notes:
- Capabilities marked as non-goals in the PRD (real payment processing, native mobile apps, restaurant discovery/recommendation/ML ranking, member chat, food ordering/delivery logistics, voting on dishes or placing a group food order) are excluded from this document.
- Open questions in PRD §11 (Q1–Q6) are each resolved by a stated default business rule; use cases below follow those defaults and note the governing rule. If a default changes, the linked use case and its acceptance criteria must be revisited.
- `Status` values: `NOT_IMPLEMENTED`, `IN_PROGRESS`, `COMPLETED`. Every use case below is newly derived from the PRD and is set to `NOT_IMPLEMENTED`.

## Use Case Summary

| UseCase ID | Use Case Title | Status |
| --- | --- | --- |
| UC-001 | Sign up and log in with email and password | COMPLETED |
| UC-002 | Stay logged in across requests and servers | COMPLETED |
| UC-003 | Log out ends the session everywhere | NOT_IMPLEMENTED |
| UC-004 | Create a group | NOT_IMPLEMENTED |
| UC-005 | Join a group via invite link or code | NOT_IMPLEMENTED |
| UC-006 | View the groups a user belongs to | NOT_IMPLEMENTED |
| UC-007 | Scale a single group to 200,000 members without affecting other groups | NOT_IMPLEMENTED |
| UC-008 | Show round status and time remaining in "My groups" | NOT_IMPLEMENTED |
| UC-009 | Owner manages the group's restaurant list | NOT_IMPLEMENTED |
| UC-010 | View restaurant details | NOT_IMPLEMENTED |
| UC-011 | Degrade gracefully when restaurant details are slow or unavailable | NOT_IMPLEMENTED |
| UC-012 | Owner opens a round with a closing time | NOT_IMPLEMENTED |
| UC-013 | Round closes automatically at its closing time | NOT_IMPLEMENTED |
| UC-014 | Owner closes a round early with confirmation | NOT_IMPLEMENTED |
| UC-015 | Determine the round winner, with random tie-break | NOT_IMPLEMENTED |
| UC-016 | Round closing responds immediately regardless of group size | NOT_IMPLEMENTED |
| UC-017 | View past rounds and their winners | NOT_IMPLEMENTED |
| UC-018 | A round with no votes ends with "No decision today" | NOT_IMPLEMENTED |
| UC-019 | Cast a vote for a restaurant in an open round | NOT_IMPLEMENTED |
| UC-020 | Enforce at most one vote per member per round | NOT_IMPLEMENTED |
| UC-021 | Change a vote until the round closes | NOT_IMPLEMENTED |
| UC-022 | Reject votes submitted after the round closes | NOT_IMPLEMENTED |
| UC-023 | Duplicate or retried vote submissions count once | NOT_IMPLEMENTED |
| UC-024 | Votes submitted near the closing boundary resolve consistently | NOT_IMPLEMENTED |
| UC-025 | Member always sees their current vote while the round is open | NOT_IMPLEMENTED |
| UC-026 | View live vote counts per restaurant | NOT_IMPLEMENTED |
| UC-027 | Counts shown to other members may lag by up to 5 seconds | NOT_IMPLEMENTED |
| UC-028 | Member sees their own latest vote immediately | NOT_IMPLEMENTED |
| UC-029 | Results show counts only, never voter identity | NOT_IMPLEMENTED |
| UC-030 | Notify every member when a round closes | NOT_IMPLEMENTED |
| UC-031 | Deliver at most one notification per member per round | NOT_IMPLEMENTED |
| UC-032 | Set aside permanently failing notifications without blocking others | NOT_IMPLEMENTED |
| UC-033 | Upload a lunch photo to a round | NOT_IMPLEMENTED |
| UC-034 | View the photo feed with previews | NOT_IMPLEMENTED |
| UC-035 | Load photos quickly for geographically distant members | NOT_IMPLEMENTED |
| UC-036 | Reject photos over the size limit | NOT_IMPLEMENTED |
| UC-037 | Remove photos after the retention period | NOT_IMPLEMENTED |
| UC-038 | Pay (simulated) for a lunch order | NOT_IMPLEMENTED |
| UC-039 | Prevent a retried payment from charging twice | NOT_IMPLEMENTED |
| UC-040 | Rate-limit a member's vote submissions | NOT_IMPLEMENTED |
| UC-041 | Viewing pages and results is never rate-limited | NOT_IMPLEMENTED |
| UC-042 | Show a clear message when a member is rate-limited | NOT_IMPLEMENTED |
| UC-043 | Isolate rate limiting so one flooding user doesn't slow others | NOT_IMPLEMENTED |
| UC-044 | Each service exposes health status for routing | NOT_IMPLEMENTED |
| UC-045 | Operators see latency, traffic, errors and saturation per service | NOT_IMPLEMENTED |
| UC-046 | Operators are alerted before users notice problems | NOT_IMPLEMENTED |
| UC-047 | Operators trace one request across services | NOT_IMPLEMENTED |

## Detailed Use Cases

### UC-001 — Sign Up And Log In With Email And Password

- **Status:** COMPLETED
- **Depends On:** None
- **Description:** A user creates an account with their name, email and password, or logs in with existing credentials, so they can access their groups. (FR-AUTH-01)
- **Acceptance Criteria:**
  - Given a new email address and a password, when the user submits sign-up, then an account is created and the user is logged in.
  - Given a registered email and correct password, when the user submits login, then the user is authenticated.
  - Given a registered email and an incorrect password, when the user submits login, then login is rejected with a clear error and no session is created.
  - Given an already registered email, in any letter case, when the user submits sign-up, then it is rejected with a clear error and no second account is created.
  - Given a missing name, an invalid email or a password under 8 characters, when the user submits sign-up, then it is rejected with a message identifying the problem and no account is created.
  - Given an unregistered email, when the user submits login, then it is rejected with the same error as a wrong password.

### UC-002 — Stay Logged In Across Requests And Servers

- **Status:** COMPLETED
- **Depends On:** UC-001
- **Description:** A logged-in user's session remains valid across requests regardless of which backend server handles them, so the user is never unexpectedly signed out. (FR-AUTH-02)
- **Acceptance Criteria:**
  - Given a logged-in user, when subsequent requests are handled by a different server instance, then the user remains authenticated.
  - Given a logged-in user (e.g. Ben, as in PRD §5.2 J1), when he returns to the app after a week, while his session is still valid, then he is not asked to log in again.
  - Given a logged-in user, should remain logged in for certain time. When session is expired, then user must be logged in again

### UC-003 — Log Out Ends The Session Everywhere

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-001, UC-002
- **Description:** A user can log out, ending their session on every server, so a logged-out session can never be reused. (FR-AUTH-03)
- **Acceptance Criteria:**
  - Given a logged-in user, when they log out, then the session is invalidated on all servers.
  - Given a session invalidated by logout, when a request is retried with the old session token against any server, then the request is rejected as unauthenticated.

### UC-004 — Create A Group

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-001
- **Description:** A logged-in user creates a group and becomes its owner, gaining the rights described in BR-01, BR-12 and BR-18. (FR-GRP-01)
- **Acceptance Criteria:**
  - Given a logged-in user, when they create a group, then the group exists and the user is recorded as its owner.
  - Given a newly created group, when its restaurant list is inspected, then it is empty until the owner adds restaurants (UC-009).

### UC-005 — Join A Group Via Invite Link Or Code

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-004
- **Description:** The owner generates an invite link or code, and anyone who has it can join the group as a member, per BR-13. (FR-GRP-02)
- **Acceptance Criteria:**
  - Given an owner's group, when the owner requests an invite, then a join link or code is produced.
  - Given a valid invite link (e.g. Priya in PRD §5.2 J1), when a logged-in user opens it, then they become a member of that group.
  - Given no invite link or an invalid one, when a user tries to view or join the group, then access is denied and the group is not visible to them.

### UC-006 — View The Groups A User Belongs To

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-004, UC-005
- **Description:** A user can see the full list of groups they are a member or owner of. (FR-GRP-03)
- **Acceptance Criteria:**
  - Given a user who belongs to one or more groups, when they open "My groups", then every group they belong to is listed.
  - Given a user who belongs to no groups, when they open "My groups", then the list is empty.

### UC-007 — Scale A Single Group To 200,000 Members Without Affecting Other Groups

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-004, UC-005
- **Description:** A group such as a food creator's fan group can grow to 200,000 members without degrading the experience of members in other, smaller groups. (FR-GRP-04)
- **Acceptance Criteria:**
  - Given a group with up to 200,000 members, when members join, vote or view results, then membership operations succeed without error.
  - Given one group at 200,000 members under load, when a member of an unrelated smaller group uses the app, then that member observes no added latency or errors attributable to the large group.

### UC-008 — Show Round Status And Time Remaining In "My Groups"

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-004, UC-012
- **Description:** For each group a user belongs to, "My groups" shows whether today's round is open and how much time remains before it closes. (FR-GRP-05)
- **Acceptance Criteria:**
  - Given a group with an open round closing at 12:15, when a member (e.g. Ben in PRD §5.2 J1, at 11:05 with 1 h 10 min left) opens "My groups", then that group shows "voting open" and the remaining time.
  - Given a group with no open round today, when a member opens "My groups", then that group shows no open-round status.

### UC-009 — Owner Manages The Group's Restaurant List

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-004
- **Description:** The group owner adds, edits and removes restaurants on the group's list; the same list is reused for every round until changed, per BR-12 and BR-18. (FR-RST-01)
- **Acceptance Criteria:**
  - Given a group owner, when they add a restaurant (e.g. Mario's Pizzeria, as in PRD §5.2), then it appears on the group's restaurant list.
  - Given a group owner, when they edit or remove a restaurant, then the list reflects the change for all future rounds.
  - Given a non-owner member, when they attempt to add, edit or remove a restaurant, then the action is rejected.

### UC-010 — View Restaurant Details

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-009
- **Description:** Members can view each restaurant's name, cuisine, menu, rating and today's opening hours to help them decide how to vote. (FR-RST-02, BR-17)
- **Acceptance Criteria:**
  - Given a restaurant on the group's list, when a member views it, then its name, cuisine, rating and today's opening hours are shown.
  - Given a restaurant's menu, when a member taps "Menu", then its menu items are shown (e.g. Udupi Krishna Bhavan: masala dosa, idli, meals thali, as in PRD §5.2).

### UC-011 — Degrade Gracefully When Restaurant Details Are Slow Or Unavailable

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-010
- **Description:** If the service providing menus, ratings or opening hours is slow or unavailable, restaurant names and vote buttons still load instantly, and voting still works. (FR-RST-03, NFR-10)
- **Acceptance Criteria:**
  - Given restaurant detail lookups are slow or failing, when a member opens the round, then restaurant names and vote buttons render immediately.
  - Given unavailable menu, rating or hours data, when a member views a restaurant, then a placeholder ("Details not available right now") is shown instead of blocking the page.
  - Given the restaurant detail service is degraded, when a member casts a vote, then the vote still succeeds.

### UC-012 — Owner Opens A Round With A Closing Time

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-004, UC-009
- **Description:** The group owner opens a round, which uses the group's existing restaurant list and a closing time (default 12:15 in the group's time zone), per BR-01, BR-02 and BR-03. (FR-RND-01)
- **Acceptance Criteria:**
  - Given a group owner with a non-empty restaurant list, when they open a round and accept the default closing time, then the round opens with closing time 12:15 in the group's time zone (e.g. Sam's team, PRD §5.2 J1, at 09:30).
  - Given a group owner, when they open a round with a custom closing time, then the round closes at that time instead of the default.
  - Given a group that already has an open round today, when the owner or a non-owner member attempts to open another round that same day, then the attempt is rejected per BR-02.
  - Given a non-owner member, when they attempt to open a round, then the action is rejected per BR-01.

### UC-013 — Round Closes Automatically At Its Closing Time

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-012
- **Description:** A round closes on its own, without owner action, at the closing time set when it was opened. (FR-RND-02)
- **Acceptance Criteria:**
  - Given an open round with closing time 12:15, when the clock reaches 12:15 in the group's time zone, then the round transitions to closed automatically.
  - Given a round that has closed automatically, when any member views it, then the app shows "Voting closed" and the winner (UC-015).

### UC-014 — Owner Closes A Round Early With Confirmation

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-012
- **Description:** The owner can end a round before its scheduled closing time, after explicitly confirming the action, per BR-04. (FR-RND-02, FR-RND-06)
- **Acceptance Criteria:**
  - Given an open round, when the owner taps "Close now", then the app asks for confirmation before closing.
  - Given the owner confirms early closing (e.g. Sam at 11:55 once all 10 members have voted, PRD §5.2 J1), when confirmation is given, then the round closes immediately and winner determination (UC-015) and notification (UC-030) proceed as on a scheduled close.
  - Given the owner is prompted to confirm, when they cancel instead, then the round remains open.
  - Given a non-owner member, when they attempt to close the round early, then the action is rejected.

### UC-015 — Determine The Round Winner, With Random Tie-Break

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-013, UC-014, UC-019
- **Description:** When a round closes, the restaurant with the most votes is declared the winner; if two or more restaurants are tied for the most votes, one is chosen at random and shown as a roulette spin, per BR-09 (default per Q6). (FR-RND-03)
- **Acceptance Criteria:**
  - Given a closed round where one restaurant has strictly more votes than any other, when the winner is computed, then that restaurant is the winner.
  - Given a closed round where two or more restaurants are tied for the most votes (e.g. Mario's 6 and Sakura 6, PRD §5.2 J1 at 12:15), when the winner is computed, then one of the tied restaurants is picked at random and the app shows a roulette spin animation before declaring it, e.g. "Today's lunch: Sakura Kitchen".
  - Given the same tied vote distribution across repeated rounds, when the winner is computed each time, then the choice is independently randomized and not deterministic in favor of any one tied restaurant.

### UC-016 — Round Closing Responds Immediately Regardless Of Group Size

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-014, UC-030
- **Description:** Closing a round, whether automatic or owner-triggered, responds to the owner immediately even for a 200,000-member group; member notification happens asynchronously afterward. (FR-RND-04, NFR-08)
- **Acceptance Criteria:**
  - Given a group with 200,000 members and an open round, when the owner closes the round, then the owner sees "Round closed. Winner: ..." in under 200 ms without waiting for notifications to be sent (e.g. Meera, PRD §5.2 J3, at 12:30).
  - Given a round just closed for a 200,000-member group, when notification delivery is measured, then it completes within 5 minutes without delaying the owner's close confirmation.

### UC-017 — View Past Rounds And Their Winners

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-015
- **Description:** Members can look back at previous rounds for their group and see which restaurant won each one. (FR-RND-05)
- **Acceptance Criteria:**
  - Given a group with one or more closed rounds, when a member views round history, then each past round's date and winner (or "No decision today") is shown.
  - Given a group with no past rounds, when a member views round history, then the history is empty.

### UC-018 — A Round With No Votes Ends With "No Decision Today"

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-013, UC-014
- **Description:** If a round closes with zero votes cast, it ends with "No decision today" instead of a winner, per BR-10 (default per Q5). (FR-RND-07)
- **Acceptance Criteria:**
  - Given an open round with no votes cast by anyone, when the round closes (automatically or early), then the result is "No decision today" and no restaurant is declared winner.
  - Given a round that ended with "No decision today", when the close notification is sent (UC-030), then its message says "No decision today" rather than naming a winner.

### UC-019 — Cast A Vote For A Restaurant In An Open Round

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-012
- **Description:** A member votes for one restaurant in an open round; the vote selects where the group eats, not what anyone eats, per BR-05 and BR-17. (FR-VOT-01)
- **Acceptance Criteria:**
  - Given an open round and a member who has not yet voted, when they select a restaurant (e.g. Ben selects Mario's Pizzeria, PRD §5.2 J1 at 11:10), then their vote is recorded for that restaurant and they see "Your vote: Mario's Pizzeria".
  - Given a member who votes, when the vote is for a restaurant on the group's list, then the vote applies only to the restaurant choice, never to a dish.

### UC-020 — Enforce At Most One Vote Per Member Per Round

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-019
- **Description:** Each member has exactly one effective vote per round, even under concurrent or retried submissions, per BR-05. (FR-VOT-02)
- **Acceptance Criteria:**
  - Given a member who has already voted, when they submit another vote in the same round, then it replaces their existing vote rather than adding a second vote.
  - Given concurrent vote requests from the same member in the same round, when both are processed, then exactly one vote for that member is counted in the final tally.

### UC-021 — Change A Vote Until The Round Closes

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-019, UC-020
- **Description:** A member can change their vote any number of times while the round is open; the new choice replaces the old one, per BR-06. (FR-VOT-03)
- **Acceptance Criteria:**
  - Given a member who voted for Mario's Pizzeria, when they vote for Sakura Kitchen before the round closes, then their vote changes to Sakura Kitchen and Mario's count decreases by one while Sakura's increases by one (e.g. Ben at 11:40, PRD §5.2 J1).
  - Given a member who has changed their vote multiple times before close (e.g. Ben switching back to Mario's at 12:05), when the round closes, then only their final choice counts.

### UC-022 — Reject Votes Submitted After The Round Closes

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-013, UC-014, UC-019
- **Description:** Once a round has closed, no vote or vote change is accepted; the app explains that voting is closed and shows the winner, per BR-07. (FR-VOT-04)
- **Acceptance Criteria:**
  - Given a round that has closed, when a member attempts to vote or change their vote, then the request is rejected with "Voting closed at [time]. Winner: [winner]" (e.g. Ben at 12:17, PRD §5.2 J1).
  - Given a round that closed with "No decision today", when a member attempts to vote afterward, then the rejection message reflects that outcome instead of naming a winner.

### UC-023 — Duplicate Or Retried Vote Submissions Count Once

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-019, UC-020
- **Description:** If the same vote is submitted more than once, for example due to a client retry or a double tap on a weak network, it is counted exactly once and the member sees confirmation, per BR-15. (FR-VOT-05)
- **Acceptance Criteria:**
  - Given a member on a weak network who taps the same restaurant 3 times (e.g. Ben at 12:05, PRD §5.2 J1), when all 3 submissions reach the server, then the vote is counted once and the member sees "Vote counted: Mario's Pizzeria".
  - Given a duplicate vote submission for the same member and round, when the tally is computed, then it reflects one vote, not multiple.

### UC-024 — Votes Submitted Near The Closing Boundary Resolve Consistently

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-022, UC-023
- **Description:** A vote accepted just before the round closes, and then retried by the client after the round has closed, still shows as "vote counted" rather than an error, since the original submission already succeeded. (FR-VOT-06)
- **Acceptance Criteria:**
  - Given a vote accepted by the server a moment before the closing time, when the client retries that same vote submission after the closing time (due to a delayed response), then the member sees "vote counted", not a rejection.
  - Given a vote that never reached the server before the closing time, when it is submitted after closing, then it is rejected per UC-022, not silently accepted.

### UC-025 — Member Always Sees Their Current Vote While The Round Is Open

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-019
- **Description:** While a round is open, a member can always see which restaurant they currently have selected. (FR-VOT-07)
- **Acceptance Criteria:**
  - Given a member who has voted, when they view the round, then "Your vote: [restaurant]" is displayed for their current choice.
  - Given a member who has not yet voted, when they view an open round, then no current vote is shown.

### UC-026 — View Live Vote Counts Per Restaurant

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-019
- **Description:** Members see vote counts per restaurant that refresh on their own, about once a second, without manually refreshing the page, per BR-16. (FR-RES-01)
- **Acceptance Criteria:**
  - Given an open round with votes being cast, when a member keeps the results screen open, then counts update roughly every second without a manual refresh (e.g. Ben, PRD §5.2 J1, 11:10–12:15).
  - Given a new vote is cast, when the count is next refreshed, then the affected restaurant's count reflects it within about a second.

### UC-027 — Counts Shown To Other Members May Lag By Up To 5 Seconds

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-026
- **Description:** The counts a member sees for other members' votes may be up to 5 seconds stale, which is an acceptable trade-off for scale. (FR-RES-02, NFR-02)
- **Acceptance Criteria:**
  - Given a vote cast by one member, when a different member views the live counts, then the updated count appears within at most 5 seconds.
  - Given 5,000 viewers watching one group's results, when counts are served, then the measured staleness does not exceed 5 seconds.

### UC-028 — Member Sees Their Own Latest Vote Immediately

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-019, UC-026
- **Description:** Regardless of any lag in counts shown for others, a member always sees their own latest vote reflected immediately after casting it, per BR-16. (FR-RES-03)
- **Acceptance Criteria:**
  - Given a member casts or changes a vote, when they view their own vote status immediately afterward, then it reflects the new choice with no perceptible delay.
  - Given general result counts may lag by up to 5 seconds (UC-027), when a member checks their own vote specifically, then that is unaffected by that lag.

### UC-029 — Results Show Counts Only, Never Voter Identity

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-026
- **Description:** Members can see how many votes each restaurant has but never which member voted for which restaurant, per BR-08 (default per Q1). (FR-RES-04)
- **Acceptance Criteria:**
  - Given an open or closed round, when a member views results, then only vote counts per restaurant are shown.
  - Given a member attempts to find out who voted for a given restaurant, when they inspect the results view, then no voter identity is exposed anywhere in it.

### UC-030 — Notify Every Member When A Round Closes

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-013, UC-014, UC-015
- **Description:** When a round closes, each member of the group receives a notification stating the result, per BR-11. (FR-NOT-01)
- **Acceptance Criteria:**
  - Given a round that closes with a winner, when notifications are sent, then every member receives "Today's lunch: [winner]".
  - Given a round that closes with "No decision today", when notifications are sent, then every member receives a notification saying so instead of a winner.
  - Given a 200,000-member group's round closes, when notifications are sent, then all reachable members receive theirs within a few minutes (e.g. PRD §5.2 J3, 12:30–12:35).

### UC-031 — Deliver At Most One Notification Per Member Per Round

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-030
- **Description:** Even if parts of the notification pipeline retry, each member receives exactly one notification for a given round's close, per BR-11. (FR-NOT-02)
- **Acceptance Criteria:**
  - Given a notification delivery step is retried after a transient failure, when delivery ultimately succeeds, then the member receives exactly one notification for that round, not more.
  - Given the round-close notification job runs to completion, when delivery counts are audited for that round, then no member has more than one notification recorded.

### UC-032 — Set Aside Permanently Failing Notifications Without Blocking Others

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-030
- **Description:** A notification that keeps failing, such as to a device that no longer exists, is set aside for later review and does not delay or block delivery to other members. (FR-NOT-03)
- **Acceptance Criteria:**
  - Given one member's notification target is permanently invalid (e.g. an uninstalled app, PRD §5.2 J3, 12:35), when the round closes, then that member receives nothing, but other members' notifications are delivered on time.
  - Given a notification fails repeatedly, when retries are exhausted, then it is recorded for operator review rather than retried indefinitely.

### UC-033 — Upload A Lunch Photo To A Round

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-012
- **Description:** A member can add a photo of their lunch to a round, up to 10 MB, per BR-14. (FR-PHO-01)
- **Acceptance Criteria:**
  - Given a member viewing a round, when they upload a JPEG or PNG photo of 10 MB or less, then upload progress is shown and the photo appears in the group's feed (e.g. Ben at Sakura Kitchen, PRD §5.2 J4).
  - Given an upload in progress, when it completes, then the photo is associated with that specific round.

### UC-034 — View The Photo Feed With Previews

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-033
- **Description:** The photo feed for a round shows small previews of uploaded photos; the full-resolution photo loads only when a member taps a preview. (FR-PHO-02)
- **Acceptance Criteria:**
  - Given a round with uploaded photos, when a member opens the feed, then a grid of small previews is shown (PRD §5.2 J4).
  - Given a preview in the feed, when a member taps it, then the full photo loads.

### UC-035 — Load Photos Quickly For Geographically Distant Members

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-034
- **Description:** Photo previews load quickly even for members far from the main servers, per NFR-07. (FR-PHO-03)
- **Acceptance Criteria:**
  - Given a member far from the primary region (e.g. Kenji in Tokyo, PRD §5.2 J4), when they open the photo feed, then previews appear in about 1 second.
  - Given the same feed viewed from a nearby region, when compared to the distant case, then both meet the same approximate 1-second preview load target.

### UC-036 — Reject Photos Over The Size Limit

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-033
- **Description:** A photo larger than 10 MB is rejected with a clear message rather than uploaded. (FR-PHO-04)
- **Acceptance Criteria:**
  - Given a member attempts to upload a 15 MB photo (PRD §5.2 J4), when the upload is submitted, then it is rejected with "Photo is too large (max 10 MB)" and the photo is not added to the feed.
  - Given a photo of exactly 10 MB, when it is uploaded, then it is accepted.

### UC-037 — Remove Photos After The Retention Period

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-033
- **Description:** Photos are kept for 90 days and then removed; rounds older than that show that photos are no longer available, per BR-14 (default per Q4). (FR-PHO-05)
- **Acceptance Criteria:**
  - Given a photo uploaded more than 90 days ago, when the retention job runs, then the photo is removed from storage.
  - Given a round whose photos have been removed after 90 days, when a member opens that round's feed, then it shows "Photos no longer available" instead of broken previews.

### UC-038 — Pay (Simulated) For A Lunch Order

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-015
- **Description:** A member can make a simulated payment for a lunch order; no real payment provider is involved, per the PRD's non-goals. (FR-PAY-01)
- **Acceptance Criteria:**
  - Given a member wishes to pay for their order, when they submit a simulated payment, then it is recorded as completed without contacting a real payment provider.
  - Given a simulated payment attempt with invalid input (e.g. a negative or zero amount), when it is submitted, then it is rejected with a clear message.

### UC-039 — Prevent A Retried Payment From Charging Twice

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-038
- **Description:** If a payment request is retried, for example after a network interruption, the member is never charged more than once for the same order, per NFR-09. (FR-PAY-02)
- **Acceptance Criteria:**
  - Given a simulated payment that already succeeded, when the same payment request is retried, then no additional charge is recorded.
  - Given concurrent duplicate payment requests for the same order, when both are processed, then exactly one successful charge is recorded.

### UC-040 — Rate-Limit A Member's Vote Submissions

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-019
- **Description:** Each member can send a short burst of up to 10 votes, after which their vote rate is limited to about 1 per second, per BR-15. (FR-ABU-01)
- **Acceptance Criteria:**
  - Given a member sending votes rapidly, when they send up to 10 votes in a short burst, then all 10 are accepted.
  - Given a member who has exhausted the burst allowance (e.g. a script voting for Mario's Pizzeria 10,000 times a second, PRD §5.2 J5), when they continue sending votes, then only about 1 per second is accepted thereafter, and the excess still results in only one effective vote for that member (per UC-020), gaining the targeted restaurant no advantage.

### UC-041 — Viewing Pages And Results Is Never Rate-Limited

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-026, UC-040
- **Description:** The vote rate limit applies only to vote submissions; viewing restaurant lists, results or any other page is never throttled. (FR-ABU-02)
- **Acceptance Criteria:**
  - Given a member who has exceeded the vote rate limit, when they view results or restaurant pages, then those requests succeed without throttling.
  - Given high-frequency page views by any member, when measured against the vote rate limiter, then page views are not counted toward the vote limit.

### UC-042 — Show A Clear Message When A Member Is Rate-Limited

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-040
- **Description:** A member who exceeds the vote rate limit receives a clear message telling them to slow down, rather than a generic error. (FR-ABU-03)
- **Acceptance Criteria:**
  - Given a member over the vote rate limit, when they submit another vote, then they see "You're voting too fast, please slow down" (PRD §5.2 J5).
  - Given the member reduces their vote rate to within the allowed limit, when they submit a vote afterward, then it is accepted normally.

### UC-043 — Isolate Rate Limiting So One Flooding User Doesn't Slow Others

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-040
- **Description:** A member flooding the system with votes does not degrade vote latency or availability for other members. (FR-ABU-04, NFR-10)
- **Acceptance Criteria:**
  - Given one member flooding votes beyond the rate limit, when another member casts a vote at the same time, then that other member's vote is accepted with normal latency (e.g. Ben's votes going through instantly, PRD §5.2 J5).
  - Given a sustained flood from one account, when overall vote p99 latency is measured for other members, then it remains within the target (NFR-01).

### UC-044 — Each Service Exposes Health Status For Routing

- **Status:** NOT_IMPLEMENTED
- **Depends On:** None
- **Description:** Every backend service exposes a health status that the system uses to route traffic away from unhealthy instances. (FR-OPS-01, NFR-06)
- **Acceptance Criteria:**
  - Given a running service instance, when its health endpoint is queried, then it reports healthy or unhealthy status.
  - Given one app server becomes unhealthy or goes down, when traffic is routed, then it is directed away from that instance and users see no visible errors (PRD §5.2 J5: "A server stops").

### UC-045 — Operators See Latency, Traffic, Errors And Saturation Per Service

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-044
- **Description:** Operators have visibility into the four golden signals (latency, traffic, errors, saturation) for every service in the system. (FR-OPS-02)
- **Acceptance Criteria:**
  - Given any service in the system, when an operator opens its dashboard, then current latency, traffic, error rate and saturation are displayed.
  - Given a spike in errors or latency for a service, when an operator checks its dashboard, then the spike is visible in near real time.

### UC-046 — Operators Are Alerted Before Users Notice Problems

- **Status:** NOT_IMPLEMENTED
- **Depends On:** UC-045
- **Description:** Operators receive an alert for a developing problem before users are affected enough to report it, per NFR-11. (FR-OPS-03)
- **Acceptance Criteria:**
  - Given a service's error rate or latency crosses an unhealthy threshold, when the condition persists, then an alert is raised to operators within 5 minutes.
  - Given no incidents reported by users for a given problem, when the alert history is checked, then the corresponding alert fired before any user report existed.

### UC-047 — Operators Trace One Request Across Services

- **Status:** NOT_IMPLEMENTED
- **Depends On:** None
- **Description:** Operators can follow a single slow or failing request as it passes through multiple services, to identify where the problem originated. (FR-OPS-04)
- **Acceptance Criteria:**
  - Given a request that touches more than one service, when an operator looks it up by its trace identifier, then they can see the request's path and timing across every service it touched.
  - Given a slow request, when an operator inspects its trace, then the service responsible for the added latency is identifiable.
