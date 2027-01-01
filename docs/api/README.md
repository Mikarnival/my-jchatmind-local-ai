# Phase 07 / US-07.01: Web API contract

Status: **implemented DTO/validation/error foundation; business endpoints are contract-only and await US-07.02 review**.
The machine-readable contract is [openapi.yaml](openapi.yaml), OpenAPI 3.0.3. No Swagger UI, frontend, controller,
service probe, report reader, evaluation runner, indexing endpoint, or Agent/RAG routing integration is added here.

## Boundary and reuse

```mermaid
flowchart LR
    Client[Future apps/web API client] --> DTO[Request DTO and Bean Validation]
    DTO --> Adapter[Future US-07.02 HTTP adapters]
    Adapter --> Chat[Existing configured ChatClient]
    Adapter --> Agent[Existing BillingAgent]
    Adapter --> RAG[Existing RagService]
    RAG --> Projection[RagQueryResponse.from]
    Adapter --> Errors[ApiExceptionHandler and request ID]
```

| Method/path | Input | Successful output | US-07.02 delegation |
| --- | --- | --- | --- |
| POST `/api/chat` | ChatRequest | ChatResponse | Configured `ChatClient`, single turn |
| POST `/api/rag/query` | RagQueryRequest | RagQueryResponse | Existing `RagService.answer` and `RetrievalOptions` |
| POST `/api/billing/ask` | ChatRequest | ChatResponse | Existing `BillingAgent.chat`, preserving invoice-ID/tool rules |
| GET `/api/system/status` | None | SystemStatusResponse | Bounded read-only observations, no model generation |
| GET `/api/models` | None | ModelsResponse | Ollama installed-model inventory plus configured names |
| GET `/api/dashboard/summary` | None | DashboardSummaryResponse | Read-only counts and explicitly sourced report observations |

No shared server-side conversation is implied by these requests. Do not register one mutable JChatMindV1 instance
with `default-session` for all web users. There is no request-level model override. Unknown JSON properties are
explicitly ignored by the two request DTOs for forward compatibility; a submitted `model`, `systemPrompt`, or
`baseUrl` has no effect. Responses use camelCase, milliseconds and ratios in [0,1], not percentage strings.
All API responses will carry a server-generated UUID in `X-Request-Id` and body `requestId`.

Strict JSON reading applies only to ChatRequest and RagQueryRequest. Numeric/boolean text, string or fractional
integers, string thresholds and trailing JSON values return 400 MALFORMED_REQUEST before delegation.
The shared ObjectMapper used by domain/AI code is unchanged.

### Validation rules

- `message` / `question`: non-null, nonblank per Java `String.isBlank()` (including U+2003/U+3000), at most 8000 Java UTF-16 code units. Text is preserved, not trimmed.
  This is a character guard, not a model token-budget guarantee. OpenAPI's string-length tooling can count Unicode
  code points differently for supplementary characters; the documented Java boundary is authoritative.
- `topK`: omitted/null defaults to 3; integers 1 through 20. The upper bound belongs to HTTP validation, not a
  modification of the existing domain record. Domain defaults/filters are reused through `toRetrievalOptions()`.
- `minimumSimilarity`: omitted/null means no cutoff; finite [-1,1], inclusive. NaN/infinity are rejected.
- `documentId`: omitted/null means all documents; otherwise at most 128 UTF-16 units, starting with a Unicode letter/digit, followed by Unicode
  letters/digits, ASCII spaces, dots, underscores or hyphens. The exact ID is preserved. `policy.md`, `政策 文档.md`
  and BILLING-* round-trip. Paths, blank IDs, leading dots and other punctuation are unsupported; this is a bounded
  Web subset of domain IDs, not a promise that every custom DocumentLoader metadata ID is supported.
  These Unicode rules are enforced by Java at runtime. The portable OpenAPI 3.0.3 representation deliberately
  publishes only string type, nullability and maxLength, without a Java Unicode-category regex; it is less restrictive
  than runtime validation. Schema maxLength counts Unicode characters, while the runtime limit counts UTF-16 units.
- Future controllers must put `@Valid` on `@RequestBody`. Validation is not automatically run by a Java record's
  constructor. Do not bypass HTTP validation by calling a service first.

### RAG evidence and timings

`RagQueryResponse.from` projects one captured RagAnswer, with no second retrieval or generation:

- `retrievedChunks` retains rank, chunk/document/section IDs and observed similarity for all hits.
- `sources` comes from **actual ContextBuilder sources**, not from all retrieved hits. Source IDs support citations.
- Citation ID lists, omitted chunk IDs, generationSkipped, context characters/limit, and both timings are preserved.
- Prompts, raw context, raw chunk content, and source filesystem paths are excluded from this public DTO.
  The generated `answer` and `invalidCitationIds` are untrusted free text, preserved verbatim. Structured field
  omission is not a privacy/redaction guarantee: model text can echo paths or private content supplied in context.
  **Pre-US-07.02 design gate:** approve public model-context inputs/logical source references and an explicit
  output policy for answers and invalid citations before exposing a route. No production route or live leak is proven
  in US-07.01; broad redaction or changes to domain ContextBuilder/RagService are outside this remediation.
- No context is a successful 200 abstention with `generationSkipped=true`, not an HTTP error.
- RAG retrievalMillis includes query embedding and SQL; generationMillis is the recorded chat duration, zero when
  skipped. General/billing durationMillis measures the whole chat/agent call, including any billing tool round trips.
- A model name is server configuration. Installed availability does not prove which weights are loaded or that
  generation will succeed. No judge is called for these chat APIs.

## Unified error contract

The custom error contract and request-ID filter apply only to `/api` and `/api/**`, including unknown API routes.
Non-API framework errors retain Spring behavior without custom codes or request-ID headers.
Uses Spring MVC `ProblemDetail` / `ResponseEntityExceptionHandler`, `application/problem+json`:

```json
{
  "type": "urn:jchatmind:problem:validation-error",
  "title": "Bad Request",
  "status": 400,
  "detail": "One or more request fields are invalid.",
  "instance": "urn:uuid:00000000-0000-4000-8000-000000000001",
  "code": "VALIDATION_ERROR",
  "requestId": "00000000-0000-4000-8000-000000000001",
  "errors": [{"field": "message", "message": "message must not be blank"}]
}
```

This is a contract example, not a captured runtime response. Field errors are sorted by field/message, without
rejected values. `instance` is a unique occurrence ID, not a URL containing query text. The request-ID filter
ignores incoming `X-Request-Id`; it does not create an authentication or session identity.

| HTTP | code | Meaning |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | Invalid DTO fields or MVC method constraints |
| 400 | MALFORMED_REQUEST | Missing/unreadable JSON or invalid request representation |
| 404 | RESOURCE_NOT_FOUND | Missing route or confirmed missing resource |
| 405 | METHOD_NOT_ALLOWED | Wrong method; framework Allow header is retained |
| 415 | UNSUPPORTED_MEDIA_TYPE | Unsupported request content type |
| 503 | CAPABILITY_DISABLED | RAG profile/capability is not enabled |
| 503 | DEPENDENCY_UNAVAILABLE | A required service cannot be used |
| 503 | MODEL_UNAVAILABLE | Configured model is unavailable |
| 504 | UPSTREAM_TIMEOUT | A required service timed out |
| 502 | UPSTREAM_BAD_RESPONSE | Required upstream response is unusable |
| Other framework status | HTTP_ERROR | Framework status retained with a generic public message |
| 500 | INTERNAL_ERROR | Unexpected failure, including unclassified IllegalArgumentException |

`ApiException` carries a known public code and optional private cause. **Actual upstream exception translation is
US-07.02 work**: this advice does not guess whether an arbitrary exception came from Ollama, SQL or a billing tool.
Do not treat every IllegalArgumentException as a bad user request. Raw exceptions, JDBC URLs, credentials, stack
traces, request payloads and private cause messages are not returned by the handler. Future adapters must account
for Spring AI wrapping tool-call failures, and must not infer a 404 from an LLM's natural-language answer.
No catch-all conversion of an invalid judge response into an incorrect answer is introduced.

## Status and models semantics

Status observations identify OLLAMA, POSTGRESQL, PGVECTOR, BILLING_API, CHAT_MODEL and EMBEDDING_MODEL.
Every unperformed/unknown check remains UNKNOWN; clients must not interpret a missing entry as UP.
When RAG is intentionally disabled, its database/vector checks can be DISABLED and do not degrade the configured
feature set. Other required DOWN/NOT_CONFIGURED/UNKNOWN observations produce DEGRADED. `/system/status` still
returns 200 with partial results, whereas `/models` reports 503/504 if its required inventory request cannot succeed.

Ollama inventory checks must not pull models or generate embeddings/text. Model UP means installed/available,
not loaded or successfully tested. PostgreSQL connectivity and pgvector extension/schema readiness are separate
observations. Billing health must use a documented non-mutating check; the upstream health endpoint has not yet
been confirmed. An HTTP reachability response alone must not be advertised as verified invoice functionality.
No status probe, background scheduler, timeout policy, CORS rule or network client is implemented in this story.

## Dashboard source contract

Each metric has `value`, `unit`, `availability`, `reason`, `numerator`, `denominator`, `sampleCount` and `source`.
`source` contains a source type, **safe logical reference**, optional genuine runId and original measuredAt.
`observedAt` on the response is the summary read time; it must not overwrite an unknown historical timestamp.
Do not derive an experiment timestamp from file modification time or invent an execution ID absent from an artifact.

| Availability | value | Required presentation/interpretation |
| --- | --- | --- |
| AVAILABLE | Finite non-negative number | A genuine zero is allowed; ratio must match numerator/positive denominator |
| NO_DATA | null | No report/observations exist; display No Data |
| NOT_AVAILABLE | null | Source disabled, unreachable, malformed or unsupported; display Not Available |
| NOT_APPLICABLE | null | No eligible denominator, e.g. 0/0; never substitute a perfect or zero score |

Non-AVAILABLE requires a reason. Available ratios retain numerator/denominator; latency means retain positive
sampleCount. Counts are integers and vector dimensions positive integers. Source reference rejects absolute paths
and dot-dot segments. The DTO enforces these value-state invariants; it does not compute or fetch any metrics.

Dashboard group constructors and field-specific OpenAPI schemas enforce the expected unit and source kind
for every field, including unavailable metrics. These checks do not prove actual provenance: the future trusted
assembler must verify the logical reference mappings below, real observations, timestamps and report denominators.
Reference labels are safely formatted but are not authenticated or fixed to one literal by the DTO/schema.
Source readers and report assembly remain US-07.02 work.

### Exact source mappings for US-07.02

| Field | Authoritative source and definition | Unavailable/undefined handling |
| --- | --- | --- |
| knowledgeBase.documentCount | KNOWLEDGE_FILES / `knowledge-billing`: successfully loaded Markdown documents via existing DocumentLoader; local default root `src/main/resources/knowledge/billing` | Missing/unreadable/invalid root: NOT_AVAILABLE; an accessible empty directory legitimately gives 0 |
| knowledgeBase.indexedDocumentCount | DATABASE / `active-corpus`: distinct stored document_id for the exact EmbeddingConfiguration model/chunking/prefix filter | RAG disabled or SQL unavailable: NOT_AVAILABLE; no historical substitution |
| knowledgeBase.chunkCount | DATABASE / `active-corpus`: existing repository.count(configuration), not an unfiltered count | Same; a compatible but empty corpus gives 0 |
| knowledgeBase.embeddingDimensions | DATABASE / `billing-chunks-schema`: observed fixed vector dimension of the active billing_chunks schema | Missing schema/SQL unavailable: NOT_AVAILABLE; configured/historical 768 is not silently returned as a live observation |
| evaluation.toolExactMatch | HISTORICAL_REPORT / `agent-quality-legacy`: strict CSV toolPassed true rows / all report rows; existing evaluator compares ordered tool names and arguments exactly | No report: NO_DATA; invalid booleans/rows: NOT_AVAILABLE |
| evaluation.requiredFactMatch | Same artifact: per-case `Facts matched` flag from exact legacy responseReason grammar; all annotated strings must match under existing case-insensitive substring rule | Missing/unparseable flag: NOT_AVAILABLE; do not substitute responsePassed or call it semantic accuracy |
| evaluation.currencyCompliance | Same artifact: per-case `Currency check passed` flag from legacy grammar, preserving the original evaluator's rule | Same; do not infer currency compliance from responsePassed |
| evaluation.overallPassRate | Same artifact: CSV overallPassed true rows / all report rows, preserving original tool AND response AND no-error definition | Same; this is Agent quality, not an overall RAG/platform accuracy |
| performance.retrievalLatency | HISTORICAL_REPORT / `rag-generation-v1`: mean captured answer.retrievalMillis over records with an actual RagAnswer | Missing report: NO_DATA; no observations: NOT_APPLICABLE with sampleCount=0 |
| performance.generationLatency | Same original execution/report: mean answer.generationMillis over records with RagAnswer; skipped generation's genuine 0 is retained | Same; no second generation |
| performance.judgeLatency | Same original report: mean judge.judgeMillis over actual judge attempts, including failed validation attempts | Same; sampleCount is timed attempts, not validated semantic judgments |

Legacy responseReason grammar is exactly `Facts matched: true|false; Currency check passed: true|false`.
Adapters must parse an RFC-compatible CSV with quoted/multiline cells, validate the entire relevant column/flag set,
and fail a metric explicitly rather than drop malformed rows or award zero. Currency-rule pass uses **all legacy
case rows**, matching ResponseAccuracyEvaluator: forbidCurrency=false yields a pass without a prohibition. It is
not a claim about a newly filtered subset. Per-case required-fact pass is not the fraction of individual fact entries.
An empty valid CSV gives no eligible ratio (NOT_APPLICABLE). Non-validation errors are not dropped to improve rates.

Prospective config names for US-07.02 are `jchatmind.web.knowledge-root` and `jchatmind.web.reports-root`; no binding
or reader is added now. For local development, reports-root can be `target`; a packaged deployment must explicitly
provide persistent resources/reports rather than rely on the repository layout. Known artifact mappings are:

- `agent-quality-legacy` → `agent-evaluation/quality-report.csv` under reports-root.
- `rag-generation-v1` → `rag-experiments/generation-evaluation/generation-evaluation.json`.
- `rag-judge-v3` → `rag-experiments/generation-evaluation-v3/generation-evaluation.json`, **not** the default performance source.

Do not expose a caller-controlled report path, scan `.local-backups`, serve raw files, or depend on test classes at
runtime. A future read-only adapter can use existing Jackson and persisted aggregates; existing evaluators remain
in src/test. Absent report, invalid JSON, unsupported structure and an empty eligible set are distinct states.
File/report catalogs must be confined to explicitly configured roots and known formats.

The v3 judge replay inherits old retrieval/generation durations and records a newer judging event. Do not combine
these as one new end-to-end execution. Its originalFileSHA256/latencyNote metadata and per-metric timestamps must
remain meaningful if that report is later made selectable. No current metric is allowed to borrow a plausible value
from an unrelated run. Judge protocol acceptance (13/16 historically) is not answer correctness or overall pass rate.

### Evidence available at assessment time, not hardcoded defaults

The local source tree contained five knowledge documents. Historical baseline artifacts recorded 13 indexed chunks,
Agent tool/fact-rule pass 4/4, currency/overall pass 1/4, and RAG generation v1 16 captures with only two validated
judgments. These are provenance-qualified observations, not live API return values. Reports may disappear after clean.
Unknown CSV model/dataset revision/time stays unknown. No sensitive runtime captures or raw reports belong in this change.

## Review and verification

- Request DTOs/default mapping and response projection reuse the existing RetrievalOptions/RagAnswer/ContextBuilder.
- MockMvc exercises only test fixture routes; no business Controller exists in production source.
- Tests cover body/method validation, malformed bodies, framework headers/statuses, correlation IDs, privacy, source
  projection, null-vs-zero metrics, historical timestamps and OpenAPI/DTO drift.
- OpenAPI tests parse YAML, resolve local references, assert methods/status/media and fixed field types/requiredness/
  nullability/bounds, and reject in-memory contract/status-map mutations. Boot MVC slice tests load application web
  configuration without services; standalone tests retain independently specified public error/status expectations. This is not a
  substitute for a complete OpenAPI metamodel validator or US-07.02 live endpoint conformance testing.

```powershell
mvn '-Dtest=ApiRequestValidationTest,ApiResponseContractTest,ApiExceptionHandlerTest,OpenApiContractTest,ApiMvcConfigurationTest' test
mvn '-Dtest=*,!JChatMindV1Test,!LlmEvaluationTest' test
```

Keep all RUN_* live experiment flags unset for regression. No Ollama, Billing API, PostgreSQL, corpus mutation,
frontend, new evaluation framework, or stash operation is required. The only new dependency is the Boot-managed
validation starter. Existing application configuration and business/evaluation code remain unchanged.
