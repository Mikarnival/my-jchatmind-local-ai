# US-07.01 review remediation

This is the Developer handoff for the bounded remediation, not independent approval. Business routes remain
contract-only. No model/backend call, database operation, indexing, frontend, status probe or report reader was added.
Baseline: `feature/web-foundation`, HEAD `82a72a5d46b11b7ae0d0e35be7ea6294ac242074`; compare this task against
the intake file copies, not HEAD (the original US-07.01 foundation was already pending).

## Findings register

| Finding | Classification | Disposition | Verification and correction | Regression evidence |
| --- | --- | --- | --- | --- |
| US0701-01 | confirmed defect, High | RESOLVED | Boot MVC red run accepted number/boolean text, fractional/string/empty topK, string similarity, numeric documentId/question and trailing JSON. A request-only converter now copies the Boot mapper, rejects scalar coercion and trailing values, and never writes responses or mutates the shared mapper. | `ApiMvcConfigurationTest` rejects bad types with fixed `400 MALFORMED_REQUEST` before fixture delegation; omitted/null defaults, nullable filters and ignored unknown properties survive. Shared Boot mapper still accepts numeric text, string topK and trailing JSON; unrelated MVC map inputs retain prior coercion. |
| US0701-02 | confirmed defect, Medium | RESOLVED | Boot MVC red run accepted Unicode-only whitespace. `NonBlankText` now follows Java `String.isBlank()` without rewriting input. | HTTP tests cover empty, ASCII, U+2003/U+3000 for message/question, reject before delegation with `400 VALIDATION_ERROR`, preserve valid surrounding whitespace, and distinguish missing/null text from null bodies. Direct validation regressions also pass. |
| US0701-03 | confirmed defect, Medium | RESOLVED | Intake YAML lacked 415 on all POSTs and a discoverable common 405 response. Added shared 415/405 responses, ProblemDetail media, request-ID header and Allow. | OpenAPI independently asserts every operation's method, status set, input/output media and response references; MVC tests exercise 415 and 405/Allow on each of three test POST fixtures. |
| US0701-04 | confirmed compatibility defect within the supported subset, Medium | RESOLVED | Loader source and baseline QA probe confirm filename fallback `policy.md` was returned but rejected as input. Web IDs now support Unicode letters/digits, ASCII spaces, dots, underscores and hyphens, starting with a letter/digit; at most 128 UTF-16 units, preserved exactly. | Temporary plain Markdown `policy.md` and `政策 文档.md` are loaded, projected and passed back to RetrievalOptions unchanged; MVC accepts both. Blank/path/control/unsupported-punctuation/oversized inputs remain invalid. This explicitly bounded subset does not support every possible domain metadata ID. |
| US0701-05 | confirmed contract defect, Medium | RESOLVED | Baseline DTO/source inspection and independent baseline QA confirmed field/unit/source mismatch acceptance. All Dashboard group constructors now enforce each field's Unit and SourceType, even for unavailable metrics; field-specific OpenAPI allOf schemas narrow both. | Tests reject historical chunk count, database COUNT or database RATIO pass rate, and non-millisecond or database-source latency; exercise each group field and preserve true zero, missing report, unavailable database, zero denominator and no-sample semantics. |
| US0701-06 | potential risk, Medium | DEFERRED | No production route or observed live leak exists. Structured projection omits prompt/context/chunk content/path fields, but answer and invalidCitationIds remain untrusted text passed through unchanged. No domain ContextBuilder/RagService change or generic redaction was introduced. | Controlled projection test explicitly records the current free-text boundary. This does **not** prove privacy. Before US-07.02 exposes RAG, approve public model-context inputs/logical source references and an output policy for answers and invalid citations. |
| US0701-07 | design choice with prospective compatibility risk, Low | RESOLVED | Boot MVC red run showed custom request IDs on non-API errors. The custom advice now uses the filter's exact `/api` or `/api/**` boundary; non-API framework errors use Spring behavior, and unrelated exceptions are rethrown to its normal resolution. | Application MVC slice checks API/non-API missing routes and wrong methods: unknown API remains 404 RESOURCE_NOT_FOUND with ID; non-API has no custom code/ID; API 405 retains Allow. No application route was invented. |
| US0701-08 | confirmed coverage defect, Low | RESOLVED | Intake tests omitted independent operation/type/bound assertions and CI selected only old tests. Expanded assertions, fixed literal HTTP statuses/public details, added Boot-configured MVC tests, selected all five API classes in existing CI job, removed stale CI-deferred README note. | In-memory mutations change topK20 to21, POST toGET, remove415, and change dependency503 to502; each is rejected by the corresponding assertion. HTTP status assertions use literal expectations independently of the production enum. |
| US0701-R1-09 | confirmed contract defect, Medium | RESOLVED | Round1 independent Reviewer and QA found that the Java Unicode-category documentId regex was misleading in OpenAPI 3.0.3's portable regex dialect. Removed only that published pattern, retained string/nullability/maxLength and explicitly documented the stricter runtime Unicode/UTF-16 policy. No runtime ID behavior changed. | New contract assertions fail against the round1 schema (10 tests, 2 expected failures), require no pattern or additional portable restrictions, and check supported ASCII/Unicode examples and length/type/null boundaries. Empty/path strings are explicitly allowed by the underconstrained schema, while the existing HTTP regressions continue to reject them. No Java regex is presented as ECMAScript verification. |

All RESOLVED dispositions above are proposed for independent Reviewer adjudication; the Developer cannot approve them.
No finding was silently rejected. Finding06 remains an explicit future design dependency, not a claimed privacy fix.

## Independent review history

Round1 returned **CHANGES_REQUESTED** for the confirmed blocking Medium US0701-R1-09; independent QA reproduced it.
This bounded correction addresses that finding only. Round2 independent review and mandatory QA remain pending;
the Developer does not approve the correction or reset the three-round budget.

## Checks actually run

- First new Boot MVC regression against the baseline production code: **16 tests, 12 expected failures**;
  `target/us0701-red.log`. The failures independently reproduced findings01/02/07 before production edits.
  Findings04/05 also have the Orchestrator's independent immutable-baseline QA probes and source evidence.
- Initial API-only verification: **52 passed**, zero failures/errors/skips; `target/us0701-api-tests.log`.
  Subsequent added null-body and independent response-bound checks are included in the final suite below.
- Pre-round1 deterministic regression: **221 reported, 201 passed, 20 skipped, zero failures/errors**;
  `target/us0701-full-tests.log`. The five Web classes contribute **54 passed**.
- US0701-R1-09 regression against the round1 machine contract: **10 tests, 2 expected failures**;
  `target/us0701-r109-red.log`. The assertions detect both the forbidden pattern and the misleading schema shape.
- Post-correction focused checks (OpenAPI, request validation, configured MVC): **33 passed**, zero failures/errors/skips;
  `target/us0701-r109-focused.log`.
- Final post-correction deterministic regression: **222 reported, 202 passed, 20 skipped, zero failures/errors**;
  `target/us0701-r109-full.log`. The five Web classes contribute **55 passed**. Runtime Java files are byte-identical
  to the round1 frozen snapshot; only three API documents and OpenApiContractTest changed for this correction.
- Command: `mvn -o '-DargLine=-javaagent:C:/Users/xinru/.m2/repository/org/mockito/mockito-core/5.17.0/mockito-core-5.17.0.jar' '-Dtest=*,!JChatMindV1Test,!LlmEvaluationTest' test`.
  All existing `RUN_*` variables were captured, unset in the process, and restored in `finally` with their exact values.
  Offline mode avoids Maven metadata writes outside the workspace; the already cached Mockito agent avoids blocked
  dynamic attachment. Initial online Maven failed at a restricted `.m2` metadata write; initial uninstrumented Mockito
  startup was stopped before the successful deterministic runs. No dependency/version change was needed.
- `git diff --check` passes. Intake SHA-256 comparison found no out-of-scope file drift; branch, HEAD, Git index and
  stash OIDs remain unchanged. The Orchestrator performs final snapshot and preservation verification.

The 20 existing skips comprise gated model/backend/evaluation/pgvector/optional-offline experiments and the existing
disabled factual-negation test. Neither real-chat test class was selected. No live behavior or production route is
claimed tested. The Boot MVC slice loads application web configuration with test-only fixtures and no AI/JDBC services;
it supplements the standalone boundary tests.

## Remaining risks and handoff

- Finding06's public-context/output-policy decision is required before Web RAG wiring.
- Dashboard validation enforces declared unit/source kind, not real provenance. Safe logical reference labels,
  original timestamps, actual measurements and report denominators must be verified by the future trusted assembler
  against the documented mapping. No metrics reader or evidence authentication is implemented.
- Web ID support is deliberately bounded; other domain IDs need an explicit later compatibility decision. There is
  no alias database or migration. Unicode length is measured in Java UTF-16 units; client tooling can count differently.
  The portable OpenAPI ID schema intentionally underconstrains runtime Unicode/blank/path rules; clients must handle
  runtime validation errors even for strings accepted by the machine schema. No Java Unicode regex is published.
- OpenAPI checks are deterministic structural/contract assertions, not a complete OpenAPI metamodel validator or a
  claim of future live endpoint conformance. The CI selection is updated but no remote CI execution is claimed.
- Independent review and mandatory API QA for the final frozen snapshot are pending Orchestrator dispatch.
  No commit, push, merge, stage, branch, stash or global-configuration operation is authorized by this handoff.

Developer is ready to stop writing and freeze for independent review. This document does not grant
`READY_FOR_HUMAN_APPROVAL`; only the Orchestrator can report that after independent review and mandatory QA.
