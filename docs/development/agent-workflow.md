# Automatic development, review, and QA workflow

This repository uses an Orchestrator -> Developer -> independent Reviewer -> risk-based QA -> fix/re-review -> human approval workflow. [AGENTS.md](../../AGENTS.md) is the concise entry point. User instructions and applicable more specific instructions remain binding. Do not silently expand scope to satisfy a gate.

## What makes the workflow automatic

During an active Codex session with these instructions loaded, the Orchestrator must delegate implementation, automatically spawn an independent Reviewer after every completed user story or acceptance unit, wait for the review, assign required independent QA, and manage fixes and re-review. The user does not need to request review or regression checks separately. A multi-story task cannot defer every review until the end; the combined delivery also needs evidence for its final snapshot and relevant interactions.

The project files do not install a filesystem watcher, background agent, Git hook, or CI service. They do not enforce a gate outside the active session. A fresh session may be needed to load new instructions or configuration. Client support and discovery behavior vary; do not assert that TOML role discovery was exercised unless an actual supported runtime test established that fact.

The custom role files use the documented standalone format (`name`, `description`, `developer_instructions`). They deliberately omit model/reasoning overrides and inherit parent settings. The project configuration requests subagents and at most three concurrent subagent threads. It does not modify global settings.

Use native subagent support. If the runtime supports selecting a named custom agent, select the appropriate role. If its spawn API has no role selector, the Orchestrator must read the corresponding `.codex/agents/*.toml` instructions and explicitly include them with the bounded task, AC, snapshot, and evidence in the spawn message. Do not invent unsupported API arguments or assume a role file was automatically applied. Record how role instructions were supplied. If native subagents, capacity, or necessary tools are unavailable, report `BLOCKED`; do not present Orchestrator or Developer self-review as independent review.

Independence means a separate agent context and its own examination of the artifacts, not necessarily a different model/provider. Give review and QA the original requirements and implementation evidence, while requiring them to form their own conclusions. Role prompts restrict behavior but do not create read-only sandboxes. Native permissions remain inherited from the parent; runtime approvals must not be bypassed.

## Roles

| Role | Responsibility | Limits |
| --- | --- | --- |
| Orchestrator | Define AC/scope, capture baseline, assess risk, assign roles, freeze snapshots, wait for evidence, consolidate findings, manage up to three rounds, report the gate | Cannot replace independent review with its own judgment or authorize protected actions |
| Developer | Implement assigned scope, perform relevant checks, report files/tests/risks, verify and fix confirmed findings | Cannot approve its work or finally dismiss its own blocker; no silent expansion |
| Reviewer | Read requirements, actual scoped diff, complete scoped untracked files, relevant context, and tests; independently assess correctness and scope | No production edits or frozen-artifact edits; report in chat unless assigned a separate report area |
| QA | Independently assess AC, negative and boundary cases, regression and policy bypass risks; run relevant deterministic checks | No production edits; use scratch copies for potentially mutating checks; no automatic live-data/model/database experiments |
| Human | Approve protected actions and resolve escalated scope/architecture decisions | Silence is not approval; a quality gate does not perform an approved action |

Review and QA must be agents separate from the Developer and from each other. They may run sequentially within capacity. The Orchestrator must wait for actual results; a spawn acknowledgment or a pending task is not a completed review.

## Intake, scope, and baseline

1. Read the user request, applicable instructions, and relevant project context. Define each acceptance unit with observable AC, allowed files/areas, exclusions, tests, and risk triggers. Obtain human approval when a proposed major architecture/scope change needs it; continue useful authorized independent work where possible.
2. Record branch and base commit (`git rev-parse HEAD`), index state, dirty tracked paths, and untracked paths. Record hashes for pre-existing files at risk of accidental modification. Preserve branch/HEAD, all unrelated dirty content, index, stashes, and global configuration unless the user specifically authorizes a change.
3. Separate the new task delta from pre-existing changes. Name the approved review scope explicitly. A tracked file already dirty at intake needs a baseline comparison that isolates new task changes; a `git diff HEAD` alone may include unrelated prior work. An untracked directory must be enumerated to individual scoped files and read in full.
4. Assign Developer implementation with AC, file boundaries, baseline, prohibited actions, required checks, and reporting expectations. Parallel writers require disjoint owned paths and coordination; stop all scoped writers before review.

For the initial installation of this workflow, scope is exactly the seven new workflow files: `AGENTS.md`, this guide, `.codex/config.toml`, and the four `.codex/agents/*.toml` role files. Pending US-07.01 source, documentation, and POM changes are excluded and receive no retroactive approval. This historical installation boundary does not authorize or constrain a later task independently approved by the user.

## Freeze and identify the exact review snapshot

After the Developer handoff, the Orchestrator stops all scoped writers and records a snapshot manifest. Include the base commit, acceptance-unit ID, complete ordered scoped path list, each file's SHA-256 content hash (or explicit deletion marker), and its tracked/untracked status. Include all approved dirty and untracked content, not only a patch. Name the comparison baseline so the reviewer can separate this task from prior work. Use an unambiguous canonical manifest format, such as UTF-8 JSON with ordered entries and normalized relative paths; a SHA-256 of those manifest bytes is the snapshot ID. Keep the manifest/report in chat or an explicitly allowed report area; do not create unapproved repository artifacts.

The Reviewer reads the actual diff against that comparison baseline and the full contents of scoped untracked/new files. The Reviewer and QA independently verify the supplied path hashes and base commit before reporting. Never modify frozen artifacts during review or QA. Checks that generate output in a frozen location must use a scratch copy; ordinary build output outside the frozen scope still must respect the user's workspace constraints. A reviewer's assertion without inspecting the actual scoped files is insufficient.

Recompute and compare the manifest after review/QA and before announcing the final gate. Any scoped source/content drift, scope change, or base-commit change invalidates prior approval and affected QA evidence; freeze the new snapshot and obtain independent review and required QA again within the three-round budget. Unrelated workspace drift is not covered by approval and must be investigated for preservation without silently broadening scope. Reports always bind agent ID, snapshot ID, acceptance unit, and round.

## Review, findings, and fixes

Reviewer outcomes:

- `APPROVED`: no unresolved findings that block the gate.
- `APPROVED_WITH_COMMENTS`: only explicitly nonblocking comments remain; each has a disposition/risk.
- `CHANGES_REQUESTED`: a confirmed blocker requires correction or adjudication.
- `BLOCKED`: required scope, evidence, access, environment, or independence is missing. This is not approval.

Use a consolidated findings register with stable IDs. Each finding includes severity (`Critical`, `High`, `Medium`, `Low`, or `Info`), blocking status, evidence, file/line, related AC, test/reproduction, proposed correction, and disposition. Separate observations from confirmed defects and identify uncertainty. Critical and High findings block readiness; confirmed blocking Medium findings also block it. Lower severity does not automatically make an AC failure nonblocking. An unverified material issue requires pause/investigation, not a clean approval.

The Developer verifies each finding, fixes confirmed defects in scope, and supplies test evidence. For disagreements, record the evidence and proposed disposition; the independent Reviewer adjudicates. The Developer cannot dismiss its own blocking finding. If resolution needs new architecture, scope, real-data access, or a protected action, pause that dependency and escalate to the human instead of silently implementing it.

Every fix, including an apparently small wording/configuration change after approval, produces a new snapshot that must be independently reviewed. QA failures enter the same findings register and fix/re-review loop. Required QA must pass for the final snapshot; run relevant regressions again after fixes.

**Maximum three review rounds per acceptance unit, including the initial review.** Round 1 examines the initial implementation. Rounds 2 and 3 independently re-review corrected snapshots, including the whole affected scope and prior finding dispositions. A QA-discovered defect that changes the snapshot consumes the next review round too. Do not reset the counter by renaming the unit or re-spawning an agent. If round 3 returns `CHANGES_REQUESTED`, or new drift needs a fourth review, stop and escalate with the unresolved register. Do not apply a fourth unreviewed fix and claim it approved. Human direction can establish a new bounded follow-up task, but cannot turn missing review evidence into a pass.

## Risk-based QA

QA is mandatory for changes involving business logic, APIs/contracts, persistence/data transformations, security/permissions, important architecture, or governance/approval controls. This workflow installation changes governance and approval controls, so it requires independent QA even though it adds only documentation/configuration. For low-risk changes outside those categories, the Orchestrator may record `NOT_REQUIRED` with explicit scoped reasoning; required QA cannot be waived by calling a change documentation-only.

QA defines checks independently from Developer tests. Cover AC plus relevant negative, boundary, and regression cases. For governance changes, exercise deterministic scenarios: unavailable subagents, third-round failure, dirty/untracked scope, drift after approval, disputed blocker, missed QA trigger, and protected-action requests. Test checks in scratch copies where mutation is needed. Report actual commands/scenarios, expected versus observed outcomes, and limitations; do not invent executions or claim prompt rules are hard runtime enforcement.

QA outcomes are `PASS`, `FAIL`, `BLOCKED`, or `NOT_REQUIRED` with an explicit reason. `PASS` requires sufficient actual evidence for the assigned scope and final snapshot. `FAIL` feeds confirmed defects into the findings register. `BLOCKED` means necessary checks could not be completed, and blocks a mandatory gate. Lack of a live model/database is not a reason to run experiments automatically; choose deterministic checks or report a material verification limitation.

## Project validation and safe execution

Keep Java 17, Spring Boot 3.5.8, Spring AI 1.1.0, Maven, and JUnit conventions. Do not upgrade dependencies or refactor unrelated code. Preserve Ollama names `llama3.1:8b` and `nomic-embed-text`, explicit indexing, and `rag-pgvector` isolation. No automatic corpus writes, reindexing, or real-user-data/database operations. Keep unrelated experiments separate and avoid sensitive report commits. Dashboard metrics require real measurements.

Run checks appropriate to the change. Documentation/configuration-only work can use schema/parsing, link/path, scope/hash, and deterministic policy scenario checks without Maven, Ollama, or PostgreSQL. Do not add tests that merely mirror trivial reversible edits.

For relevant Java changes, the deterministic baseline is:

```powershell
mvn '-Dtest=*,!JChatMindV1Test,!LlmEvaluationTest' test
```

Before this command, capture all existing process environment variables whose names begin `RUN_`, unset those experiment flags only for the test process or in a scoped `try/finally`, and restore their exact previous names/values afterward. Never change persistent/global environment settings. Confirm test selection and report actual counts/results. Opt-in real Ollama, PostgreSQL, billing-backend, and evaluation experiments require relevant scope and any applicable authorization; do not infer them from the deterministic command. Avoid repeated tests after a clean relevant pass unless a change or unresolved concern warrants it.

Search with `rg` first. Use native PowerShell end-to-end for Windows filesystem operations; verify resolved absolute paths before recursive move/delete. Never compose destructive commands across shells. No reset/clean/stash/index/global-config operation is implicit in this workflow.

## Final quality gate and human approval

`READY_FOR_HUMAN_APPROVAL` requires all of the following for the same final snapshot:

- AC satisfied, authorized scope respected, and applicable build/tests passed (or an explicitly justified nonapplicability).
- A separate Reviewer has returned `APPROVED` or `APPROVED_WITH_COMMENTS` with only nonblocking comments.
- Mandatory independent QA has returned `PASS`; `NOT_REQUIRED` is reasoned and allowed only outside mandatory triggers.
- No Critical/High or confirmed blocking Medium findings, unresolved AC failures, unverified material issues, or approval blockages remain.
- Remaining nonblocking risks, test limitations, exact evidence, and iteration count are documented; final hashes still match.

Otherwise report `CHANGES_REQUIRED` for unresolved confirmed defects or `BLOCKED` for missing evidence, ambiguity, unavailable independent agents, exhausted rounds, or permission/access dependencies. Never label partial review as ready.

Human approval is required for major architecture/scope changes, real-user-data operations, **each** commit/push/merge, stash writes/apply/delete, and production deployment. Existing explicit authorization is sufficient only when it covers that exact action and current snapshot; do not ask repeatedly when it already does. Read-only stash inspection is distinct from a stash mutation. No automatic review/fix/test step authorizes a protected action. When approval is the remaining step, present the concrete reviewable result, explain the exact action needing approval, and stop before performing it. Runtime permission gates still apply even where task authorization exists; never bypass them.

## Practical templates

### Orchestrator -> Developer handoff

```text
Acceptance unit / user story:
User authorization and applicable instructions:
AC (observable):
Allowed files/areas and explicit exclusions:
Branch/base commit; baseline dirty/untracked preservation:
Risk assessment and mandatory QA triggers:
Required checks; forbidden live-data/experiment/protected actions:
Deliverables: implementation, test evidence, files, risks; no self-approval.
```

### Developer -> Orchestrator handoff

```text
Acceptance unit; AC addressed:
Implementation and exact changed/new/deleted files:
Baseline preservation evidence:
Checks actually run and results; checks omitted with reasons:
Known limitations, assumptions, and risks:
Findings verified/fixed/disputed with evidence (if rework):
Ready to stop writing and freeze for independent review: yes/no
```

### Independent review assignment and report

```text
Assignment: role instructions supplied via [named role / explicit prompt].
Acceptance unit; original requirements/AC; allowed scope/exclusions:
Base commit/comparison baseline; manifest; snapshot ID; round (1..3):
Read actual scoped diff and full scoped untracked files; verify hashes.
No production/frozen-artifact edits. Report in chat or assigned report area.

Report: reviewer agent ID; unit; snapshot ID; round:
Status: APPROVED | APPROVED_WITH_COMMENTS | CHANGES_REQUESTED | BLOCKED
Scope read and hash verification; actual checks/evidence:
Findings/register entries; prior finding adjudications:
Remaining nonblocking comments/risks; limitations:
```

### Independent QA report

```text
QA agent ID; acceptance unit; snapshot ID; review round:
Required? Trigger or explicit NOT_REQUIRED reason:
AC/scenarios; negative/boundary/regression cases:
Actual commands or scenario checks; expected/observed results:
Scratch-copy location if used; no frozen-artifact edits:
Status: PASS | FAIL | BLOCKED | NOT_REQUIRED
Findings/register entries; coverage limitations; hash verification:
```

### Consolidated findings register

| ID | Severity | Blocking? | Evidence and file/line | AC | Test/repro | Proposed correction | Disposition/adjudicator |
| --- | --- | --- | --- | --- | --- | --- | --- |
| F-001 | Medium | Yes/No, reason | Actual evidence | AC-ID | Repro/result | Bounded correction | Open / fixed with snapshot / disputed with evidence / Reviewer decision / accepted nonblocking risk |

### Final report (use these exact field names)

```text
Completed User Stories:
Implementation Summary:
Changed Files:
Developer Test Results:
Independent Review Results: agent ID, snapshot ID, round, status, evidence
QA Results: agent ID, snapshot ID, status, mandatory trigger or exemption reason
Number of Review Iterations: include initial, maximum three
Findings and Resolutions:
Remaining Risks:
Final Quality Gate Status: READY_FOR_HUMAN_APPROVAL | CHANGES_REQUIRED | BLOCKED
```

Link relevant files/reports. State what was actually tested versus documented/configured. If awaiting approval, identify the exact protected next action and current snapshot; do not perform it implicitly.

## Configuration reference

The format and inheritance choices follow the official [subagent configuration documentation](https://learn.chatgpt.com/docs/agent-configuration/subagents). Documentation describes intended configuration support; actual role discovery must be verified in the client being used. No repository role file changes the global model, provider, approval policy, or sandbox.
