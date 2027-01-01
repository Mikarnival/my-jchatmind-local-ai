# Phase 07 foundation delivery

**Completed User Stories:** US-07.01 API foundation and Review Remediation; WF-01 Multi-Agent Workflow.
The stakeholder has accepted both units and accepted US0701-06 as `DEFERRED`, subject to the mandatory Web RAG
release gate below. This acceptance does not approve a merge or demonstrate a running Web application.
The earlier [Developer remediation handoff](../api/us0701-remediation.md) records its original pending-review state;
this delivery record captures the subsequent human acceptance.

**Implementation Summary:** US-07.01 defines the [REST contract](../api/openapi.yaml), request/response DTOs,
strict request-only JSON conversion, validation, API-scoped errors and Dashboard metric placement rules.
Business endpoints remain contract-only. WF-01 defines automatic independent review, required risk-based QA,
frozen snapshots, up to three review rounds and explicit human approval boundaries in [AGENTS.md](../../AGENTS.md)
and the [workflow guide](agent-workflow.md).

## Accepted snapshots and evidence

| Unit | Final reviewed snapshot SHA-256 | Accepted scope |
| --- | --- | --- |
| US-07.01 remediation | `1e312c2b48ef30cac5e7d5003d040393624da4e822d5cd32198eb6fd2fe8228b` | 25 complete foundation files; 17 files changed by remediation relative to its intake |
| WF-01 | `d057c218e5ffaa04536d4eecdb7b71aa15d676ac005cc412cf455a819e6a7df5` | Seven project guidance/configuration files |

**Changed Files:** US-07.01 is committed as `b404f5a953ab9c60eb5681b9751d96145a874594`: the
`src/main/java/com/mika/jchatmind/web/` and `src/test/java/com/mika/jchatmind/web/` files, API documentation,
README, validation dependency and CI test selection. WF-01 consists of `AGENTS.md`, `docs/development/agent-workflow.md`,
`.codex/config.toml` and the four `.codex/agents/*.toml` role definitions. This delivery adds only this record;
the accepted source snapshots are preserved. Private manifests, raw runtime reports and local backups stay outside Git.

**Developer Test Results:** US-07.01's final deterministic regression reported **222 tests: 202 passed, 20 skipped,
zero failures/errors**, including **55 API tests passed**. The skips are existing opt-in/disabled experiments;
the two real-chat test classes were not selected. No live-service conformance is claimed. WF-01 passed five TOML
parses, UTF-8/whitespace, local-link, instruction-size and required-report-field checks; no Java code changed for WF-01.

**Independent Review Results:** US-07.01 Reviewer `/root/us0701_remediation_reviewer_r1` returned
`APPROVED_WITH_COMMENTS` for its final snapshot in round 2. WF-01 Reviewer `/root/workflow_reviewer_r1` returned
`APPROVED` for its final snapshot in round 1. Both inspected actual scoped files/diffs and verified snapshot hashes.
These are separate agent contexts; model diversity and fresh-client named-role discovery were not established.

**QA Results:** API/security QA `/root/us0701_remediation_qa` returned `PASS` for the final US-07.01 snapshot:
**61 tests passed** (55 API tests plus six independently authored checks), plus **11 Node contract scenarios**.
Scratch-only old-contract and wrong-status mutations produced the expected failures; restored files passed.
Governance QA `/root/workflow_qa_r1` returned `PASS` for WF-01, covering the acceptance criteria, five TOMLs,
preservation/link checks, in-memory snapshot drift/scope checks and ten static/tabletop policy scenarios.
Tabletop checks are not execution of an automated workflow state machine or OS/CI enforcement.

**Number of Review Iterations:** US-07.01 remediation used two native post-fix rounds (first `CHANGES_REQUESTED`,
then `APPROVED_WITH_COMMENTS`); WF-01 used one round. The original external remediation report remains intake evidence.
The three-round budget was not reset to obtain approval.

**Findings and Resolutions:** US0701-01 through US0701-05, US0701-07, US0701-08 and the independently discovered
OpenAPI regex portability defect US0701-R1-09 are `RESOLVED`. US0701-06 remains `DEFERRED` as a prospective privacy
risk; no production Web RAG route or observed live leak was established. WF-01 had no blocking findings.

## Mandatory Web RAG safety acceptance: US0701-06

Accepting deferral is **not security acceptance for Web RAG**. A Web RAG API must not be enabled or exposed until
all of the following are satisfied, with evidence bound to its exact implementation snapshot:

1. Approve the public model-context inputs, logical source references and output policy. Explicitly decide which
   knowledge may leave the backend and how private paths, raw internal context and secrets are excluded.
2. Implement that boundary for structured responses **and untrusted generated text**, including `answer` and
   `invalidCitationIds`. Omitting DTO fields alone does not prevent a model from echoing private context.
3. Demonstrate deterministic regression/canary cases for private source paths and prohibited context/secret markers,
   including a simulated model response that echoes them. Verify allowed answers/citations still work and the
   approved policy is enforced on response and error paths. Use synthetic data, not real secrets or user data.
4. Obtain independent security-focused code review and QA `PASS` for the final snapshot, record remaining risks,
   and obtain explicit human security acceptance before enabling or exposing the Web RAG API.

This is a mandatory release acceptance condition, not implemented runtime enforcement. The present DTO projection
preserves generated free text; it does not prove privacy. A Basic Chat-only slice does not close this finding or
authorize RAG exposure. No generic redaction or domain RAG change is introduced by this delivery record.

## Commit and PR delivery boundary

Keep three separate commits: the existing US-07.01 business/API commit `b404f5a`, a WF-01 commit containing its seven
reviewed guidance/configuration files, and a documentation commit containing this delivery record. Do not rewrite
the already pushed business commit. Preserve all unrelated local changes, stashes and local backups.

The PR targets `main` from `feature/web-foundation`. Verify CI for the final PR head and await explicit final merge
approval; do not auto-merge. The current PR URL and actual CI result belong in its delivery report, not a fabricated
success assertion here. This record requires its own independent review and mandatory governance QA before delivery;
the prior unit approvals do not automatically approve new text.

## Next unit: Basic Chat vertical slice (plan only)

1. Implement only `POST /api/chat`, reusing the accepted `ChatRequest`, `ChatResponse`, validation and error contract.
   Delegate to the existing configured Spring AI `ChatClient` and Ollama `llama3.1:8b`; keep model choice server-side
   and avoid shared mutable conversation state.
2. Add the smallest runnable React + TypeScript + Vite client under `apps/web/`: input, send action, answer display,
   loading state, duplicate-send protection and readable API/network errors. Establish the local API connection.
3. Add deterministic API tests with a mocked model, frontend interaction/error tests and a Playwright flow with
   controlled responses. Separately run an explicitly authorized real-Ollama smoke flow to demonstrate actual
   browser -> REST -> model -> browser execution; mocked tests alone do not prove this flow.
4. Freeze the completed slice, automatically run independent review and required QA, and obtain human acceptance.
   Then connect RAG (after the safety gate), Billing Agent, Dashboard and Evaluation Reports incrementally.

No controller, frontend, new dependency or model call is implemented by this record.

**Remaining Risks:** Dashboard guards validate declared units/source kinds, not actual provenance; the future
assembler must verify measurements, timestamps and denominators. The portable OpenAPI document-ID schema deliberately
underconstrains exact Java Unicode/path/UTF-16 validation. Complete OpenAPI metamodel validation, production endpoint
conformance, live dependencies and fresh-client TOML role discovery were not verified in these accepted units.
The workflow operates in an active supporting Codex session, not as a background watcher or hard sandbox.

**Final Quality Gate Status:** Both accepted units reached `READY_FOR_HUMAN_APPROVAL` before stakeholder acceptance,
which is now recorded above. New delivery-record review, actual PR CI and explicit merge approval remain separate
gates; this document does not approve itself or authorize a merge.
