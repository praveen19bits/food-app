# Harness Design for the Coding-Agent Workflow on food-app

## Context

`food-app` (Spring Boot + React "Lunch Roulette") is being built mostly by a coding agent, driven today by three local skills: `prd-to-requirements` → `requirements.md`, then `implement-usecase` per `UC-###`, with `api-design` applied where a use case touches an HTTP contract. Global skills `spring-boot-skill`, `spring-boot-react` and the Playwright MCP server are already in use. The gap: nothing yet *verifies* that generated code is correct and non-regressive, or *reviews* it, before a use case is called done. The goal is a trusted system — guardrails that catch bad agent output automatically, not just a spec process that assumes good output.

Inventory of state at the time this document was written:
- No `CLAUDE.md` anywhere in the repo.
- `pom.xml` has `spring-boot-starter-test`, Testcontainers (Postgres). **No** Checkstyle/PMD/SpotBugs/Spotless, **no** JaCoCo coverage gate. (Note: the frontend was later split into its own repo, [food-app-frontend](https://github.com/praveen19bits/food-app-frontend); `frontend-maven-plugin` no longer applies here.)
- `src/test/java/.../BaseIT.java` + `TestcontainersConfiguration.java` exist — integration-test scaffolding is already there, just a few test classes so far (`AuthControllerTests`, `SpaFallbackTests`, `FoodAppApplicationTests`).
- `docs/PRD.md` and `docs/requirements.md` already exist and are maintained by the skill chain.
- `.mcp.json` wires in the Playwright MCP server (frontend e2e), already available.
- **Not a git repository** yet — blocks diff-based `/code-review`, PR-based approval, and any CI.
- `.github/modernize/...` exists (an unrelated Java-upgrade tool's scaffold), no CI workflow.
- No `.claude/settings.json` hooks configured — nothing runs automatically after the agent edits code.

This document is a **design/recommendation document**: it specifies what to add and why, but nothing below has been wired into the repo yet. Treat each numbered section as something to greenlight individually in a future session.

## Target harness: seven layers

### 1. Spec layer (exists, needs one addition: TDD gate)
Keep `prd-to-requirements` → `requirements.md` → `implement-usecase` as-is, but insert a **test-first sub-step** inside `implement-usecase`, between "Resolve questions before implementation" and "Begin the implementation":

- Before writing any production code for `UC-###`, write the automated tests that encode its acceptance criteria, at three levels:
  - **Unit tests** for the service/domain logic the use case introduces or changes — fast, isolated, no Spring context or Testcontainers, covering edge cases and branches cheaply.
  - **Slice tests** (`@DataJpaTest`, backed by Testcontainers Postgres rather than H2, so SQL/constraint behavior matches production) for any new or changed repository query, entity mapping, or DB constraint the use case touches — proving the persistence layer against a real database without booting the full Spring context.
  - **Full integration tests** (`BaseIT`-style, full Spring context + Testcontainers Postgres) for the controller/service/repository wiring path end-to-end — proving the pieces work together, not just each layer in isolation.
  - A use case is not test-complete with only some of these: unit tests alone miss wiring/serialization/DB-constraint bugs; slice tests alone don't prove the controller contract or cross-layer behavior; full integration tests alone are slow, boot the whole context for every case, and tend to under-cover edge cases/branches that unit and slice tests catch more cheaply.
- Run them and confirm they **fail** for the expected reason (missing behavior, not a compile error or wrong fixture) — a red bar that actually tests the right thing.
- Only then implement until the same tests are green, without weakening them to pass.
- `COMPLETED` is not reachable if any acceptance-criterion test was ever edited to be easier after it initially failed, unless the user explicitly approved the change.

This turns "does the agent write correct code" into "does the agent's own red test turn green," which is checkable mechanically, not just by reading the diff.

**Example.** Say `UC-012` is "a logged-in user creates a lunch poll with a list of restaurant options." Before touching `PollService` or `PollController`:
1. Write `PollServiceTest#createPoll_rejectsEmptyOptionsList()` (unit) — run it, see it fail because `PollService` doesn't exist yet or returns the wrong thing.
2. Write `PollRepositoryTest#savesPollWithOptionsCascaded()` as `@DataJpaTest` (slice) — run it, see it fail because the `Poll`/`PollOption` entities or mapping don't exist yet.
3. Write `PollControllerIT#postPoll_returns201WithLocationHeader()` extending `BaseIT` (full integration) — run it, see it fail with a 404.
4. Only now implement `Poll`, `PollOption`, `PollRepository`, `PollService`, `PollController` until all three go green, without loosening any assertion to make them pass.

### 2. Code quality gates (pom.xml — static analysis + coverage)
Add to `pom.xml`, bound to the default `verify` lifecycle so `mvn verify` fails the build on violation:
- **Spotless** (or Checkstyle) for formatting/style consistency — cheap, deterministic, catches agent style drift.
- **PMD** or **SpotBugs** for correctness/bug-pattern static analysis (null derefs, resource leaks, etc.) — exactly the class of mistake an agent makes under time pressure.
- **JaCoCo** with a minimum line/branch coverage threshold, measured across the combined run of unit, slice (`@DataJpaTest`), **and** full integration tests (`jacoco:report-aggregate` over the `test` and `failsafe`/`verify`-phase executions), not unit tests alone — otherwise a use case could hit the threshold with shallow integration coverage while its actual branch/edge-case logic (only exercised by unit tests) or its repository/query logic (only exercised by slice tests) goes unmeasured. Apply the threshold at least to the service/controller/repository layers changed by a use case.

Once these exist, "`mvn verify` passes" becomes the single command that proves quality + tests + coverage together.

**Example.** If the agent writes a `PollService.createPoll` that opens a `Connection` manually and forgets to close it on an early-return branch, SpotBugs flags `OBL_UNSATISFIED_OBLIGATION` and `mvn verify` fails the build — before that code ever reaches a human reviewer or production. If `PollController` has a new branch (e.g. "reject polls with duplicate option names") with no test hitting it, JaCoCo's aggregate report shows that branch at 0% and fails the threshold, flagging the gap §1's TDD step should have caught.

### 3. Automatic verification loop
Two complementary mechanisms:

**a. Claude Code hook (local, per-edit feedback).** Add a `PostToolUse` hook in `.claude/settings.json` (use the `update-config` skill to add this correctly) that runs `mvn -q verify` whenever the agent finishes editing files under `src/`. On failure, the hook's output is surfaced back to the agent as the tool result, so it sees the compile/test error immediately and can self-correct in the same turn — instead of declaring victory on code that doesn't build. This is the fastest feedback loop (seconds, every edit) and should be the first thing wired up, since it directly answers "will this break."

**b. CI pipeline (repo-wide, pre-merge gate).** Once git exists (§5), add `.github/workflows/ci.yml` running: `mvn verify` (backend + the frontend-maven-plugin build), then Playwright e2e against the built app for use cases that touch the UI. This is the second, independent check — it catches anything the local hook missed (e.g. hook was skipped, or a flaky local env), and it's what should gate a PR before merge.

Both should run the *same* `mvn verify` command so there's one source of truth for "is this green," not two divergent definitions.

**Example (3a).** The agent edits `PollController.java` to add the create-poll endpoint and saves the file. The `PostToolUse` hook fires `mvn -q verify`; it fails because `PollDto` has no `@NotEmpty` on `options`, so the acceptance-criterion test added in §1 step 3 throws a 500 instead of a 400. The hook returns that failure as the tool result; the agent sees it in the same turn and adds the validation annotation, without a human ever having to notice the bug.
**Example (3b).** A week later a different use case edits `PollRepository` and accidentally breaks the cascade-save behavior `UC-012`'s slice test checks. The local hook passed (that file wasn't touched when `UC-012` was built), but CI re-runs `mvn verify` against the full test suite on the PR and catches the regression before merge.

### 4. Review & approval gates
- Require `/code-review` (at least `medium`) on the diff for each use case before `implement-usecase` is allowed to mark it `COMPLETED` — add this as an explicit step in the skill, not just a suggestion. For anything touching auth, payments, or PII, also run `/security-review`.
- Once a git remote exists, use `ship-local` (`/ship`) to get: commit → push → PR → review → watch-until-merged in one flow, rather than ad hoc commits.
- Once PRs are flowing, consider a Claude Approvals policy (`.claude/approvals.yml`, via the `claude-approvals` skill) so low-risk diffs (docs, formatting-only, test-only additions) can auto-merge while anything touching auth/payment/data-model requires a human.

**Example.** For `UC-012`, once `mvn verify` is green, run `/code-review medium` on the diff. Suppose it flags that `PollController` returns the raw `Poll` entity instead of a DTO, leaking the internal `createdByUserId` field — a real finding per `api-design`'s "don't expose internal details" principle. The agent fixes it, re-runs `mvn verify`, and only then is `UC-012` eligible for `COMPLETED`. Because this touches no auth/payment data, under a Claude Approvals policy it could later auto-merge; a hypothetical `UC-020` ("delete a user's payment method") would instead always require a human approver.

### 5. Prerequisite: git
`git init`, commit current state, add a GitHub remote. This is a hard dependency for §3b, §4, and for `/code-review` doing diff-based review at all (it currently has nothing to diff against). Do this early, before leaning on any of the other layers that assume git exists.

**Example.** `git init && git add -A && git commit -m "Initial commit"`, create a GitHub repo, `git remote add origin <url> && git push -u origin main`. After this, `implement-usecase` for `UC-012` produces a normal diff that `/code-review` can read, and `ship-local` has something to push and open a PR from.

### 6. Process guardrails (CLAUDE.md)
Add a `CLAUDE.md` (via the `init` skill or by hand) capturing house rules the agent should not have to re-derive each session: the skill chain order (PRD → requirements → TDD → implement-usecase → verify → review), the "never mark COMPLETED without a green `mvn verify` and a passed code-review" rule, package structure conventions already visible in `src/main/java/.../{config,controller,dto,entity,exception,repository,service}`, and any Spring Boot version/style conventions from `spring-boot-skill` worth pinning explicitly for this repo.

**Example.** `CLAUDE.md` contains a line like: "New entities go in `src/main/java/com/roulette/food_app/entity`, DTOs never expose entity objects directly (see `api-design`), and a use case is not `COMPLETED` until `mvn verify` is green and `/code-review` has run on its diff." A future session (or teammate) reads this once instead of rediscovering it by trial and error.

### 7. Harness documentation (so the system is self-explaining later)
Add `docs/HARNESS.md` as the single, standalone explanation of this whole system — written so someone with zero prior context (a new teammate, or a future you) can understand what it is and how it works without asking anyone. It should cover, in order:
- **Purpose**: why a harness exists around the coding agent (trust generated code without manually re-verifying every diff).
- **The flow end-to-end**: `PRD.md` → `requirements.md` (via `prd-to-requirements`) → per-`UC-###` TDD + implementation (via `implement-usecase`) → automatic verification (hook + CI) → review (`/code-review`, `/security-review`) → merge, as one diagram/narrative, not scattered across skill files.
- **Each gate, concretely**: what command or skill runs it, what "pass" means, what happens on failure, and where its config lives (e.g. "coverage threshold is enforced by JaCoCo in `pom.xml`, current minimum is X%; the pre-edit hook runs `mvn verify` and is configured in `.claude/settings.json`").
- **Status semantics**: what `NOT_IMPLEMENTED` / `IN_PROGRESS` / `COMPLETED` actually guarantee once this harness is in place (e.g. `COMPLETED` = green `mvn verify` with unit+integration coverage thresholds met, plus a passed code review) — so the status column in `requirements.md` is trustworthy to a reader who never watched the agent work.
- **How to extend it**: adding a new quality gate, changing a threshold, or modifying a skill, so the harness itself doesn't silently drift out of sync with this document.

This doc (`docs/HARNESS.md`, distinct from this planning document) should be written and kept current as each layer (§1–§6) is actually implemented, not written speculatively in advance — otherwise it documents an aspirational system rather than the real one. Treat `CLAUDE.md` (§6) as the terse "rules the agent follows" reference and `docs/HARNESS.md` as the narrative "what this is and why" reference for humans; they should cross-link rather than duplicate content.

**Example.** A section of `docs/HARNESS.md` reads: "### Coverage gate — `mvn verify` runs JaCoCo's aggregate report across unit, `@DataJpaTest` slice, and `BaseIT` integration tests; the build fails below 80% branch coverage on `service`, `controller`, and `repository` packages. Configured in `pom.xml` under the `jacoco-maven-plugin` execution named `check`. If you need to lower this temporarily, say so here with the date and reason." A reader hitting a failed build six months from now finds the threshold, its rationale, and its config location in one place, instead of grepping `pom.xml` and guessing.

## Step-by-step: how to use this harness for one use case
Once §1–§7 exist, this is the runbook a developer (or the agent) follows for every `UC-###`, start to finish, using the same `UC-012` "create a lunch poll" example throughout:

1. **Confirm the spec exists.** `UC-012` is in `docs/requirements.md` with `Status: NOT_IMPLEMENTED`, actor, description, and acceptance criteria. If it's missing or the PRD changed, regenerate via the `prd-to-requirements` skill first — don't implement against a stale spec.
2. **Invoke implementation.** Ask the agent: *"implement UC-012"* (the `implement-usecase` skill's documented trigger). It reads the use case, flags any ambiguity and waits for your answers, then flips status to `IN_PROGRESS` in both the summary table and detail section.
3. **Red tests first.** The agent writes `PollServiceTest` (unit), `PollRepositoryTest` as `@DataJpaTest` (slice), and `PollControllerIT` extending `BaseIT` (full integration) per §1, runs `mvn test` / `mvn verify`, and shows you they fail for the right reason — not a compile error.
4. **Implementation + local feedback loop.** The agent writes `Poll`, `PollOption`, `PollRepository`, `PollService`, `PollController`. Each file save triggers the §3a `PostToolUse` hook running `mvn -q verify`; failures come back to the agent immediately, so by the time it reports back the build is already green — a human shouldn't be the one who first notices a compile error.
5. **Run the real gate yourself.** Run `mvn verify` locally (or review the last run's output) and confirm: all three test levels pass, Spotless/PMD/SpotBugs report clean, JaCoCo's aggregate report meets the branch-coverage threshold on `service`/`controller`/`repository`. If anything's red, send the agent back to step 3/4 — never let it mark `COMPLETED` on a red or skipped check.
6. **Review the diff.** Run `/code-review medium` (add `/security-review` if `UC-012` touched auth/PII — it doesn't here). Resolve findings (e.g. the DTO-leak example in §4) before moving on.
7. **Ship it.** `git status`/`git diff` to sanity-check the change is scoped to `UC-012` only, then use `ship-local` (`/ship`) to commit, push, and open a PR. If a Claude Approvals policy is in place, a change like this (no auth/payment/data-model risk) can auto-merge; otherwise wait for a human approval.
8. **Close the loop in the spec.** Only after CI is green on the PR and review is resolved does the agent flip `UC-012` to `COMPLETED` in both `requirements.md` locations, and reports what was implemented, which tests were run, and their results.
9. **Update the harness doc if needed.** If this use case required a new gate, threshold change, or skill tweak, update `docs/HARNESS.md` (§7) in the same PR so the document never falls behind the real system.

If at any step something doesn't fit this flow (an ambiguous criterion, a failing gate you don't understand, a review finding you disagree with), stop and resolve it there — don't skip ahead and let a later step paper over it.

## Suggested adoption order
1. `git init` + first commit (unblocks everything else).
2. Local `PostToolUse` hook running `mvn verify` — immediate, cheap, highest leverage.
3. pom.xml quality plugins (Spotless/PMD/SpotBugs + JaCoCo threshold).
4. TDD sub-step added to `implement-usecase`.
5. CLAUDE.md house rules codifying "no COMPLETED without green verify + review."
6. CI workflow + mandatory `/code-review` (and `/security-review` where relevant) gate.
7. `ship-local`/PR flow, then Claude Approvals once PR volume justifies it.
8. Write `docs/HARNESS.md` once steps 1–6 are real, documenting the system as it actually behaves; update it whenever a gate or threshold changes.
