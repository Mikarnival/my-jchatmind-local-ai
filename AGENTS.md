# Repository agent workflow

Follow the [detailed workflow](docs/development/agent-workflow.md) for every user story or acceptance unit. Preserve the user's explicit scope, applicable more specific instructions, existing work, and runtime permission gates. These instructions authorize automatic delegation and review within that scope; they do not authorize unrelated changes or protected actions.

## Automatic roles and gates

1. **Orchestrator** defines acceptance criteria (AC), scope, baseline, risks, and assignments. Delegate implementation to a Developer. After each implementation unit, stop writers, freeze a scoped snapshot, explicitly spawn an independent Reviewer, and wait for its result without needing a user reminder. Assign independent QA when required. Never substitute self-review if native subagents or quota are unavailable: report `BLOCKED`.
2. **Developer** implements only assigned scope, performs relevant deterministic checks, and hands off evidence. It cannot approve its own work or dismiss its own blocking finding.
3. **Reviewer** independently reads the actual scoped diff and the complete contents of scoped untracked files. It reports `APPROVED`, `APPROVED_WITH_COMMENTS`, `CHANGES_REQUESTED`, or `BLOCKED`, with agent ID, snapshot ID, iteration, evidence, and findings. Reviewers make no production edits; return reports in chat unless given a separate report area.
4. **QA** independently checks AC, negative/boundary behavior, and regression risk. QA is required for business logic, API, data, security, important architecture, and governance or approval controls, including this workflow. It reports `PASS`, `FAIL`, `BLOCKED`, or `NOT_REQUIRED` with an explicit reason. Use scratch copies when checks could alter frozen artifacts; make no production edits.
5. Consolidate findings, verify them, fix confirmed defects within scope, and independently re-review every fix. Allow at most **three review rounds including the initial review**. Rounds 2 and 3 review the corrected snapshot independently. If round 3 still requests changes, stop and escalate; do not make a further unreviewed fix and claim approval. Any scoped content drift invalidates prior review and QA evidence.
6. Only the Orchestrator can report `READY_FOR_HUMAN_APPROVAL`, after AC and applicable build/tests pass, independent review approves (only nonblocking comments may remain), mandatory QA passes, no Critical/High or confirmed blocking Medium remains, risks are documented, and scope is authorized. This status grants no permission to commit, push, merge, or deploy.

Pause on scope or architecture ambiguity, an unverified material issue, an approval blockage, or unavailable independent review. Automatic review, in-scope fixes, and regression checks do not require a separate user trigger. Runtime approvals still apply and must not be bypassed.

## Human control and workspace preservation

Require explicit human approval for major architecture/scope changes, real-user-data operations, each commit/push/merge, stash writes/apply/delete, and production deployment. Existing authorization counts when it covers the exact action and current snapshot; avoid unnecessary repeat confirmation. Never infer approval from silence or `READY_FOR_HUMAN_APPROVAL`.

Record branch, HEAD, dirty/untracked baseline, and scope before editing. Preserve unrelated work byte-for-byte, the index, stashes, and global configuration unless explicitly authorized otherwise. Do not reset, clean, restore, overwrite, or stage unrelated files. Review approval covers only the named snapshot and scope; it never retroactively approves pre-existing changes.

## Project conventions

- Java 17, Spring Boot 3.5.8, Spring AI 1.1.0, Maven, and JUnit are the current baseline. Avoid dependency upgrades, broad refactors, or architecture changes without task scope.
- Preserve Ollama `llama3.1:8b` and `nomic-embed-text` conventions and `rag-pgvector` profile isolation. No automatic re-indexing, corpus writes, database mutation, or real model/backend experiment runs without the required scope and authorization.
- Prefer deterministic tests. When relevant, use `mvn '-Dtest=*,!JChatMindV1Test,!LlmEvaluationTest' test` with all `RUN_*` experiment flags unset for that process and their prior environment values restored afterward. Documentation-only checks do not require a model, database, or Maven run. Never mix unrelated experiment executions or commit sensitive reports.
- Dashboard metrics must come from real measured evidence; never fabricate them.
- Use `rg` first for searches. On Windows, use native PowerShell file operations and verify resolved targets before recursive moves/deletes. Do not compose destructive commands across shells.

## Activation and reporting

Project role definitions are in `.codex/agents/*.toml`; `.codex/config.toml` enables subagents for clients supporting that configuration. These instructions operate during an active Codex session with instructions loaded, not as a filesystem watcher, background service, or CI enforcement. A fresh session may be needed. Role discovery differs across clients; if native delegation has no named-role selector, read the role file and explicitly pass its instructions and task context when spawning. Do not claim discovery was tested unless it was.

Independent agents provide separate context and judgment, not necessarily different models. Role instructions are behavioral constraints, not read-only sandboxes; native permissions are inherited. Keep model, reasoning, provider, approval, and sandbox settings inherited from the parent session.

Use the handoff, review, QA, findings, and final report templates in the detailed workflow. Final reports must include: Completed User Stories; Implementation Summary; Changed Files; Developer Test Results; Independent Review Results; QA Results; Number of Review Iterations; Findings and Resolutions; Remaining Risks; Final Quality Gate Status.
