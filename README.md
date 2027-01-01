# JChatMind Local AI

JChatMind is a Java application and hands-on LLM Engineering / AI Quality Engineering project. It combines local LLM chat, conversation memory, a telecom Billing Agent with tool calling, evaluation datasets, and a manually implemented RAG foundation.

The current RAG workflow loads Markdown, chunks it, generates real embeddings, persists them in PostgreSQL, retrieves evidence through native pgvector SQL, and builds explicit prompts for basic grounded generation. RAG generation remains separate from the Billing Agent.

## Technology stack

| Area | Implementation |
| --- | --- |
| Runtime | Java 17, Spring Boot 3.5.8, Maven |
| Models | Spring AI 1.1.0, Ollama; llama3.1:8b for chat, nomic-embed-text for 768-dimensional embeddings |
| Persistence | PostgreSQL 16, pgvector (local verification: 0.8.1), JDBC / JdbcTemplate, PostgreSQL JDBC driver, HikariCP |
| Environment | Docker, Docker Compose, pgvector/pgvector:pg16 |
| Tests | JUnit Jupiter / Platform (JUnit BOM 6.1.3), Mockito, Spring Boot Test, Cucumber |
| Billing integration | Spring RestClient calling the separate Telecom Billing FastAPI backend |

Related backend: [telecom-billing-playwright-tests](https://github.com/Mikarnival/telecom-billing-playwright-tests).

## Architecture

### Billing Agent

```mermaid
flowchart LR
    User --> Agent[BillingAgent]
    Agent --> Chat[Spring AI ChatClient / Ollama]
    Chat --> Tools[getInvoice / compareInvoices]
    Tools --> Client[BillingClient / InvoiceComparisonService]
    Client --> API[Telecom Billing API]
    API --> Client
    Client --> Chat
    Chat --> Answer[Agent response]
```

The agent exposes tools when input contains an invoice-like ID. General questions use the model without tools. Invoice comparison calculates second amount minus first amount using BigDecimal. JChatMindV1 separately supports multi-turn chat, message-window memory, state tracking, and conversation reset.

### RAG indexing

```mermaid
flowchart LR
    Markdown --> Loader[DocumentLoader]
    Loader --> Chunker[SectionBasedChunker]
    Chunker --> Prefix[Add search_document prefix]
    Prefix --> Embedding[EmbeddingService / Ollama]
    Embedding --> Embedded[EmbeddedChunk]
    Chunker --> Embedded
    Embedded --> Repository[PgVectorRepository]
    Repository --> DB[(PostgreSQL / billing_chunks)]
```

Indexing is explicit. Ordinary application startup never re-indexes documents. The persistent baseline uses section chunks; fixed-size and sliding-window strategies remain available for controlled experiments.

### RAG retrieval

```mermaid
flowchart LR
    Question --> Prefix[Add search_query prefix]
    Prefix --> Embedding[EmbeddingService / Ollama]
    Embedding --> Repository[PgVectorRepository]
    Filters[Model / chunking / prefix / optional document] --> Repository
    Repository --> SQL[pgvector distance / threshold / order / LIMIT]
    SQL --> Results[Ranked RetrievalResult records with source chunks]
```

## Implemented features

- UTF-8 filesystem Markdown loading with deterministic filename order, stable document IDs, metadata extraction, and pinned source references.
- Fixed-size, overlapping sliding-window, and section-based chunking. Headings, tables, section IDs, source paths, and offsets are retained.
- Real single/batch embedding calls and manual Java cosine mathematics.
- Persistent VECTOR(768) storage, parameterized JDBC field mapping, transactional UPSERT, and compatibility checks.
- Exact SQL semantic search with Top-K, optional minimum cosine similarity, required model/chunking/prefix filters, optional document filter, and ID ordering to break distance ties.
- Separate deterministic tests, opt-in PostgreSQL tests, and opt-in real Ollama experiments.
- Basic RAG answers with bounded context, inspectable prompts, source labels, citation-ID validation, and separate retrieval/generation timings.

### Basic RAG generation

```mermaid
flowchart LR
    Question --> Rag[RagService]
    Rag --> Retrieval[Existing RetrievalService / pgvector]
    Retrieval --> Context[ContextBuilder / ranked whole chunks]
    Context --> Prompt[RagPromptBuilder / system and user messages]
    Prompt --> Chat[Existing ChatClient / llama3.1:8b]
    Chat --> Answer[RagAnswer / citations and timings]
    Context --> Answer
```

`RagService.answer(question, RetrievalOptions)` performs retrieval once and builds the context in retrieval order. Context entries contain a local label such as S1, chunk ID, document ID, section IDs, source path, and the original chunk content. Embedding vectors are never included. Sources retrieved from PostgreSQL, sources actually supplied to the model, and labels cited by the model are recorded separately.

The default context limit is **12000 Java UTF-16 characters**, including source labels and delimiters, not tokens. Override it with `RAG_GENERATION_MAX_CONTEXT_CHARACTERS`. Whole entries are included as a ranked prefix. If the next entry does not fit, it and all lower-ranked entries are reported in `omittedChunkIds`; text is never cut in the middle. If no entry fits, or retrieval is empty, the service returns an explicit insufficient-context response without calling the chat model.

The prompt has two literal messages: a system message with grounding/citation rules, followed by a user message containing delimited reference material and then the original question. Literal messages preserve braces in documents without treating them as template variables. Instructions require the model to acknowledge policy gaps, reject unsupported questions, treat documents as reference data rather than instructions, and avoid claims about unavailable live invoice information. No automatic RAG advisor or tools are attached.

`RagAnswer` retains the exact context and prompt. The CLI always prints the context and omissions; `RAG_DEBUG_PROMPT=true` also prints both complete messages. Model citations use `[S1]` syntax. Unknown bracketed identifiers are reported in `invalidCitationIds`, including citations to retrieved-but-omitted sources. Valid identifiers only prove that a source was supplied: support for the claim is not automatically verified. Uncited retrieved documents are not presented as supporting evidence. Retrieval/model failures propagate; an empty model response is an error.

## Getting started

Commands use PowerShell 7 from the repository root. Prerequisites: JDK 17, Maven, Ollama, Docker Desktop with Linux containers, and Docker Compose. PostgreSQL uses port 5433; Ollama uses port 11434.

### Models

```powershell
ollama pull llama3.1:8b
ollama pull nomic-embed-text
ollama list
```

Chat configuration remains in `src/main/resources/application.yml`. EmbeddingService sends text unchanged; indexing adds `search_document: ` and retrieval adds `search_query: `, including the trailing space.

### Database and credentials

Set credentials in the current shell; do not put passwords in tracked configuration:

```powershell
$env:RAG_DB_URL = 'jdbc:postgresql://localhost:5433/jchatmind_rag'
$env:RAG_DB_USERNAME = 'rag_user'
$env:RAG_DB_PASSWORD = Read-Host 'Local PostgreSQL password' -MaskInput
```

Use the existing database password for an initialized volume. Changing a Compose environment variable does not change the stored PostgreSQL password.

For a new local installation:

```powershell
# Compose reuses the installed image with pull_policy: never.
# Pull explicitly only if the image is not installed:
docker pull pgvector/pgvector:pg16
docker compose -f compose.rag.yml up -d
docker exec jchatmind-pgvector pg_isready -U rag_user -d jchatmind_rag
```

An existing running container does not need to be recreated. The Compose file retains the named volume and localhost-only port mapping. Do not remove the volume to apply application changes.

Initialize a new schema explicitly:

```powershell
Get-Content src/main/resources/db/rag-schema.sql -Raw |
    docker exec -i jchatmind-pgvector psql -v ON_ERROR_STOP=1 -U rag_user -d jchatmind_rag
docker exec jchatmind-pgvector psql -U rag_user -d jchatmind_rag -c '\d+ billing_chunks'
```

The script uses IF NOT EXISTS; it never drops tables and is not run at startup. It does not migrate an incompatible existing schema. Initialization requires extension/schema privileges.

### Running the application

```powershell
# Existing application; PostgreSQL not required:
mvn spring-boot:run

# Enable JDBC-backed RAG services:
mvn spring-boot:run '-Dspring-boot.run.profiles=rag-pgvector'
```

Default startup excludes DataSource auto-configuration. The database profile enables Spring Boot's DataSource, Hikari connection pool, JdbcTemplate, transaction manager, and TransactionTemplate. DataSource supplies JDBC connections; Hikari reuses physical connections. The JDBC driver translates Java calls into PostgreSQL protocol operations. JdbcTemplate handles JDBC resource lifecycles and exception translation. Constructor injection supplies the repository's dependencies.

Chat and agent behavior are accessible through Java services/tests; these commands do not introduce a chat UI or RAG HTTP endpoint. The Billing API is configured separately at http://localhost:8000.

If the checkout contains another executable main class (such as RagPlayground), add `-Dspring-boot.run.main-class=com.mika.jchatmind.JChatMindApplication` to application commands. The answer examples below select it explicitly.

### Explicit indexing and querying

```powershell
$env:RAG_COMMAND = 'index'
mvn spring-boot:run '-Dspring-boot.run.profiles=rag-pgvector' '-Dspring-boot.run.arguments=--spring.main.web-application-type=none'

$env:RAG_COMMAND = 'query'
$env:RAG_QUERY = 'Which contracts are billed?'
$env:RAG_TOP_K = '3'
mvn spring-boot:run '-Dspring-boot.run.profiles=rag-pgvector' '-Dspring-boot.run.arguments=--spring.main.web-application-type=none'

# Optional filters for another query:
$env:RAG_THRESHOLD = '0.65'
$env:RAG_DOCUMENT_ID = 'BILLING-BR'
mvn spring-boot:run '-Dspring-boot.run.profiles=rag-pgvector' '-Dspring-boot.run.arguments=--spring.main.web-application-type=none'

Remove-Item Env:RAG_COMMAND,Env:RAG_QUERY,Env:RAG_TOP_K,Env:RAG_THRESHOLD,Env:RAG_DOCUMENT_ID
```

Each explicit command closes its application context when finished. Remove RAG_COMMAND before normal startup. Default corpus: `src/main/resources/knowledge/billing`; override with RAG_KNOWLEDGE_PATH. Programmatic retrieval also accepts EmbeddingConfiguration filters; it rejects a model different from the configured query model.

### Explicit RAG answers

Use the already indexed corpus. The answer command never re-indexes it. Both examples use Top-K 3 and **no similarity threshold**. They also show the model settings used for the smoke experiment; these environment overrides apply only to the launched processes, not the tracked chat configuration.

PowerShell (after setting the database variables above):

```powershell
$env:RAG_COMMAND = 'answer'
$env:RAG_QUERY = 'Which contracts are billed?'
$env:RAG_TOP_K = '3'
Remove-Item Env:RAG_THRESHOLD,Env:RAG_DOCUMENT_ID -ErrorAction SilentlyContinue
$env:SPRING_AI_OLLAMA_CHAT_OPTIONS_TEMPERATURE = '0'
$env:SPRING_AI_OLLAMA_CHAT_OPTIONS_NUM_CTX = '8192'
$env:SPRING_AI_OLLAMA_CHAT_OPTIONS_NUM_PREDICT = '512'
mvn spring-boot:run '-Dspring-boot.run.main-class=com.mika.jchatmind.JChatMindApplication' '-Dspring-boot.run.profiles=rag-pgvector' '-Dspring-boot.run.arguments=--spring.main.web-application-type=none'
```

Windows Git Bash (from the repository root):

```bash
export RAG_DB_URL='jdbc:postgresql://localhost:5433/jchatmind_rag'
export RAG_DB_USERNAME=rag_user
read -rs -p 'Local PostgreSQL password: ' RAG_DB_PASSWORD; echo
export RAG_DB_PASSWORD
export RAG_COMMAND=answer
export RAG_QUERY='Which contracts are billed?'
export RAG_TOP_K=3
unset RAG_THRESHOLD RAG_DOCUMENT_ID
export SPRING_AI_OLLAMA_CHAT_OPTIONS_TEMPERATURE=0
export SPRING_AI_OLLAMA_CHAT_OPTIONS_NUM_CTX=8192
export SPRING_AI_OLLAMA_CHAT_OPTIONS_NUM_PREDICT=512
mvn spring-boot:run '-Dspring-boot.run.main-class=com.mika.jchatmind.JChatMindApplication' '-Dspring-boot.run.profiles=rag-pgvector' '-Dspring-boot.run.arguments=--spring.main.web-application-type=none'
```

The command displays the original question, retrieval options, ranked chunk IDs/sections/scores, supplied source mapping, complete context, omissions, answer, model-cited labels, invalid citations, skip status, and separate durations. Set `RAG_DEBUG_PROMPT=true` to print the complete system and user messages. Set `RAG_THRESHOLD` only when intentionally studying a cutoff; it is optional. `RAG_DOCUMENT_ID` provides the existing optional document filter.

Clean up command/model overrides afterward to avoid affecting later runs:

```powershell
Remove-Item Env:RAG_COMMAND,Env:RAG_QUERY,Env:RAG_TOP_K,Env:RAG_DEBUG_PROMPT,Env:RAG_THRESHOLD,Env:RAG_DOCUMENT_ID,Env:SPRING_AI_OLLAMA_CHAT_OPTIONS_TEMPERATURE,Env:SPRING_AI_OLLAMA_CHAT_OPTIONS_NUM_CTX,Env:SPRING_AI_OLLAMA_CHAT_OPTIONS_NUM_PREDICT -ErrorAction SilentlyContinue
```

```bash
unset RAG_COMMAND RAG_QUERY RAG_TOP_K RAG_DEBUG_PROMPT RAG_THRESHOLD RAG_DOCUMENT_ID
unset SPRING_AI_OLLAMA_CHAT_OPTIONS_TEMPERATURE SPRING_AI_OLLAMA_CHAT_OPTIONS_NUM_CTX SPRING_AI_OLLAMA_CHAT_OPTIONS_NUM_PREDICT
```

Character budgets are not token budgets: system instructions, the question, and generated output also need room in the model's token context. The experiment explicitly uses num_ctx=8192. The context builder does not estimate tokens or inspect model-side prompt truncation. Retrieval time includes query embedding and SQL; generation time covers the chat request. Model loading and connection startup can affect both timings.

### Storage and compatibility

| Java value | PostgreSQL column/type |
| --- | --- |
| Chunk ID / document ID / content / source | id, document_id, content, source: TEXT |
| UTF-16 [start, end) offsets | start_offset, end_offset: INTEGER |
| List of section IDs | section_ids: TEXT[], JDBC createArrayOf |
| float[768] | embedding: VECTOR(768), bound as [v1,v2,...] and cast in SQL |
| EmbeddingConfiguration | embedding_model, chunking_configuration, embedding_prefix: TEXT |
| Database creation timestamp | created_at: TIMESTAMPTZ, retained on UPSERT |

Offsets refer to loaded content after metadata removal, not original file byte positions. Stored chunk content has no embedding prefix. The repository validates dimensions, finite/nonzero vectors, and offset/content consistency before writing. Arrays and statements are released after use.

Repeated compatible ingestion updates rows instead of duplicating them. A conflicting model, prefix, or chunking label raises an error and rolls back that ingestion batch. Database exceptions propagate as Spring DataAccessException, not empty results. Models with equal dimensions are not interchangeable. The current schema stores model names, not model digests.

PostgreSQL calculates cosine distance with `<=>`; similarity is `1 - distance`. Thresholding, sorting, and LIMIT happen in SQL. No HNSW/IVFFlat index or Java brute-force retrieval is used.

## Tests and experiments

Run deterministic tests and the default-profile context test without PostgreSQL or Ollama inference:

```powershell
mvn '-Dtest=*,!JChatMindV1Test,!LlmEvaluationTest' test
```

Existing JChatMindV1Test and LlmEvaluationTest make real chat calls, so unfiltered `mvn test` requires Ollama and llama3.1:8b. Other external tests are opt-in through RUN_BILLING_INTEGRATION_TESTS, RUN_BILLING_AGENT_TESTS, RUN_AGENT_EVALUATION, RUN_EMBEDDING_EXPERIMENT, RUN_PGVECTOR_TESTS, RUN_RAG_RETRIEVAL_EXPERIMENT, RUN_RAG_GENERATION_EXPERIMENT, RUN_RETRIEVAL_EVALUATION, RUN_GENERATION_EVALUATION, RUN_SAVED_GENERATION_REEVALUATION, and RUN_END_TO_END_LIVE. The local-capture experiment separately uses RUN_END_TO_END_OFFLINE. Keep these unset for the deterministic command.

Controlled-vector PostgreSQL tests use a unique temporary schema, require CREATE SCHEMA permission, and remove only that schema. They test field mapping, UTF-16 offsets, persistence across connections, UPSERT, incompatible metadata rollback, ranking/ties, Top-K, thresholds, filters, and empty results:

```powershell
$env:RUN_PGVECTOR_TESTS = 'true'
mvn -Dtest=PgVectorRepositoryIntegrationTest test
Remove-Item Env:RUN_PGVECTOR_TESTS
```

The real experiment deliberately indexes the configured database and keeps corpus rows:

```powershell
$env:RUN_RAG_RETRIEVAL_EXPERIMENT = 'true'
mvn -Dtest=PgVectorRetrievalExperimentTest test
Remove-Item Env:RUN_RAG_RETRIEVAL_EXPERIMENT
```

It activates rag-pgvector itself. Results are saved in `target/rag-experiments/pgvector-retrieval-report.md`, ignored by Git. Run chunking comparison with `mvn -Dtest=ChunkingExperimentTest test`; its reusable harness returns chunks and statistics.

Focused generation tests mock the ChatModel through a real ChatClient; no database or Ollama is required:

```powershell
mvn '-Dtest=ContextBuilderTest,RagServiceTest,RagProfileIsolationTest' test
```

Run the separate real generation smoke experiment against the existing corpus:

```powershell
$env:RUN_RAG_GENERATION_EXPERIMENT = 'true'
mvn -Dtest=RagGenerationExperimentTest test
Remove-Item Env:RUN_RAG_GENERATION_EXPERIMENT
```

Git Bash equivalent: `RUN_RAG_GENERATION_EXPERIMENT=true mvn -Dtest=RagGenerationExperimentTest test`. Set database credentials first, and remove any RAG_COMMAND override before running tests. The experiment activates rag-pgvector, uses real embeddings and llama3.1:8b, performs no indexing, and checks that row count is unchanged. Artifacts under `target/rag-experiments/generation/` contain the full report, each RagAnswer as JSON, and the exact system/user prompts. Expected facts are reported for manual review; semantic answer quality is not asserted automatically.

### Evaluation datasets

`src/test/resources/evaluation/` contains general LLM facts, agent tool-selection cases, agent response-quality cases, and rag-golden-dataset.json (K01–K16). Agent quality evaluation writes `target/agent-evaluation/quality-report.csv`. Existing response evaluators use substring and currency checks; these are limited checks rather than semantic proof.

The RAG dataset contains 12 answerable cases, three documented policy gaps, and one out-of-scope question. Stable section IDs provide relevance labels independent of chunk boundaries. Golden answers are outside the indexed corpus. Comparing chunk sizes/overlap/section boundaries studies evidence retrieval; chunking statistics alone do not measure retrieval quality. Label-based retrieval evaluation and an initial structured LLM-as-a-Judge generation experiment are implemented below. These provide development feedback, not validated production quality guarantees.

### Retrieval evaluation (Phase 06.1)

Retrieval evaluation asks whether the system finds annotated evidence before a chat model generates anything. The implementation is under `src/test/java/com/mika/jchatmind/rag/evaluation/`, separate from the production pipeline and from generation-quality experiments.

```mermaid
flowchart LR
    Dataset[Golden questions and expected section IDs] --> Retrieval[Existing RetrievalService / real embeddings / SQL]
    Retrieval --> Ranking[One ranked result list per question at largest K]
    Ranking --> Prefixes[Prefixes for K=1,3,5]
    Dataset --> Metrics[Pure RetrievalMetrics calculation]
    Prefixes --> Metrics
    Metrics --> Results[Per-question metrics and missing sections]
    Results --> Report[Macro aggregates / JSON and Markdown]
```

`RetrievalMetrics.calculate(expectedSections, rankedChunkSections, k)` is a deterministic function. `RetrievalEvaluation.evaluate` retains IDs, question/category/answerability, expected labels, chunk ranks, scores, covered/missing labels, and the measured request duration. `summarize` calculates category-specific macro averages. `RetrievalEvaluationReport.write` saves machine-readable JSON and readable Markdown. No Chat Model is invoked; the opt-in experiment verifies this with a spy.

Let E be the unique expected sections, C the first K returned chunks, and r the first rank whose chunk intersects E. Use only min(K, returned count) chunks:

| Metric | Definition / output | Manual example |
| --- | --- | --- |
| Chunk Precision@K | Number of chunks intersecting E divided by K | 2 relevant chunks / K=3 = 2/3 |
| Section Recall@K | Unique covered expected sections / number of unique expected sections | Covered A from E={A,B}: 1/2 |
| Hit / Hit Rate@K | Per question: 1 if any relevant chunk occurs, otherwise 0; aggregate: mean hit | Hits {1,1,0}: 2/3 |
| Reciprocal Rank@K | 1/r if a relevant chunk occurs within K; otherwise 0 | First relevant rank 2: 1/2 |
| MRR@K | Mean reciprocal rank over eligible questions | RR {1/2,1,0}: (1/2+1+0)/3 = 1/2 |
| Expected Section Coverage | Covered/missing labels and covered/expected counts; its fraction is already Recall@K | Covered {A}, missing {B}, count 1/2; not complete |
| Complete-coverage rate | Fraction of eligible questions covering every expected section | Two fully covered questions out of three: 2/3 |
| Retrieval latency | Wall time around RetrievalService, including embedding and SQL; mean/min/max per measured request | Calls of 3 and 8 ms have mean 5.5 ms |

The shared hand example is E={A,B}, ranked labels=[{X},{A},{A},{B}], K=3: P=2/3, R=1/2, Hit=1, RR=1/2. Repeating A improves neither section recall nor coverage. One chunk containing both A and B counts once for precision but covers both expected labels.

Precision always divides by **requested K**, even if a threshold leaves fewer results. One relevant result at K=3 gives precision 1/3, not 1. Empty retrieval with nonempty E gives zero P/R/Hit/RR. Nonpositive K is rejected. Empty expected labels give undefined scores (`null` in JSON, `n/a` in Markdown), not zero; these questions are excluded from relevance means. Empty groups also have undefined means. Policy-gap cases evaluate retrieval of documentation stating the policy is unspecified, not retrieval of a commercial policy that does not exist.

Aggregate relevance scores are **macro means**, giving each eligible question equal weight: 15 eligible questions overall, 12 answerable, three documented gaps. K16 is reported separately through candidate counts and scores. Expected Section Coverage is descriptive rather than a duplicate averaged recall metric. Hit and RR measure finding at least one label, so they can be high while multi-section recall remains incomplete.

#### Running the evaluation

Use the existing database credentials from Getting Started; do not re-index. Default comparison: K=1,3,5, no threshold, section chunks, nomic-embed-text. The test makes one real retrieval request per question at K=5, then scores prefixes at K=1 and K=3. Those smaller-K scores are **derived ranking metrics**, not separately measured latencies.

PowerShell:

```powershell
$env:RUN_RETRIEVAL_EVALUATION = 'true'
$env:RAG_EVAL_KS = '1,3,5'
Remove-Item Env:RAG_EVAL_THRESHOLD,Env:RAG_EVAL_DOCUMENT_ID -ErrorAction SilentlyContinue
mvn -Dtest=RetrievalEvaluationExperimentTest test
Remove-Item Env:RUN_RETRIEVAL_EVALUATION,Env:RAG_EVAL_KS
```

Windows Git Bash:

```bash
unset RAG_EVAL_THRESHOLD RAG_EVAL_DOCUMENT_ID
RUN_RETRIEVAL_EVALUATION=true RAG_EVAL_KS=1,3,5 mvn -Dtest=RetrievalEvaluationExperimentTest test
```

Optional `RAG_EVAL_THRESHOLD` sets minimum cosine similarity; `RAG_EVAL_DOCUMENT_ID` narrows the existing document filter. `RAG_EVAL_KS=3` runs only K=3. Record these choices when comparing runs; do not calibrate a production threshold using only these 16 development questions. The test disables CLI commands even if RAG_COMMAND was left in the shell, so evaluation never invokes indexing or answering.

Reports: `target/rag-experiments/retrieval-evaluation/retrieval-evaluation.json` and `retrieval-evaluation.md`. They include configuration, dataset/corpus SHA-256 fingerprints, category counts, every ranking and score, missing labels, aggregate denominators, incomplete cases, out-of-scope candidates, metric definitions, and measured latency. The read-only transaction and before/after corpus fingerprint check protect the indexed data. No database records or dataset annotations are changed. Keep model weights fixed as well as model names for cross-run comparisons.

Deterministic tests require no Ollama or PostgreSQL:

```powershell
mvn -Dtest=RetrievalMetricsTest test
```

#### Observed baseline and Top-K comparison

With 13 existing section chunks, no threshold, and the unchanged K01–K16 dataset, the 15 eligible questions produced:

| K | Precision | Recall | Hit rate | MRR | Complete coverage |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 0.6000 | 0.5667 | 0.6000 | 0.6000 | 0.5333 |
| 3 | 0.2889 | 0.7667 | 0.8667 | 0.7222 | 0.6667 |
| 5 | 0.2267 | 0.9333 | 0.9333 | 0.7389 | 0.9333 |

At baseline K=3, answerable cases had recall 0.7917 and MRR 0.7361; policy-gap cases had recall and MRR 0.6667. K13 and K14 retrieved SC-01 first. K15 did not retrieve its annotated SC-01 within five results. All 12 answerable cases covered all their expected labels at K=5; that is label coverage, not proof of complete evidence or generation correctness.

At K=3, missing labels were: K02 (CL-01), K05 (BR-04), K06 (PL-02), K12 (BR-02), K15 (SC-01). K12 illustrates the distinction: SC-02 was first, giving Hit=1 and RR=1, but only one of its two expected sections was present, giving Recall=1/2.

K16 returned 1/3/5 candidates for those K values. Its five similarities were approximately 0.473648, 0.473091, 0.468418, 0.468007, 0.462122. These are unrelated billing candidates returned by unfiltered Top-K; ordinary recall and RR are undefined for this case.

Annotations are intentionally unchanged and may omit alternative evidence. For example, K05 retrieved BR-02 (which discusses duplicate checks), but only BR-04 is annotated. K15 retrieved CL-02, which mentions proration limitations, but the annotated section is SC-01. Such nonmatches count against these label metrics without establishing that all returned text is useless. A later annotation audit should be separated from benchmark tuning.

Larger K improved label recall here while reducing precision because its denominator increases and more unannotated chunks enter the ranking. No smaller-K latency improvement was measured: reports time only the largest-K request. This is a small development benchmark, not an independent production-quality test set. Fixed question order, startup overhead, caches, mutable model tags, incomplete labels, and partial section overlap limit interpretation. No LLM output or factual answer quality is assessed.

#### Python learning companion

```powershell
python experiments/06-retrieval-evaluation/metrics_learning.py
```

This standalone standard-library example uses lists of chunk labels, sets for unique section coverage, and dictionaries for results. `evaluate` calculates the same P/R/Hit/RR definitions; `macro_average(results, 'rr')` calculates MRR while excluding None. Its examples include duplicate labels, missing evidence, one chunk covering multiple labels, fewer than K results, and an out-of-scope case. Hand assertions verify the examples; the demonstrated MRR is 0.5. Python is not part of the production runtime or Maven build.

### Observed local retrieval baseline

With nomic-embed-text, section chunks, and exact SQL search, ingestion loaded five documents, generated 13 chunks with 768 dimensions, and stored 13 rows. Repeating ingestion kept 13 rows. All queries used Top-K 3:

| Golden case | Expected section | Leading result without threshold | Cosine similarity | With threshold 0.65 |
| --- | --- | --- | ---: | --- |
| K01: Which contracts are billed? | BR-02 | BR-02 | 0.744095 | Three results retained |
| K13: How many days do I have to pay? | SC-01 | SC-01 | 0.644287 | No results; correct limitation section lost |
| K16: How do I bake sourdough? | None | PL-01 (irrelevant) | 0.473648 | No results |

Threshold 0.65 is exploratory, not calibrated. Top-K alone returns billing text for unrelated questions. High similarity is not proof of truth: the earlier real-vector experiment also produced high similarity for contradictory eligibility statements. These three queries are observations, not a held-out benchmark.

### Observed basic generation smoke results

With Top-K 3, no threshold, a 12000-character context budget, temperature 0, num_ctx 8192, and num_predict 512:

| Case | Supplied sections (rank order) | Observed generated behavior | Retrieval / generation |
| --- | --- | --- | --- |
| K01 | BR-02, CL-02, CL-01 | Listed all four eligibility checks, including customer existence, and cited S1 | 2812.09 / 5321.50 ms |
| K13 | SC-01, PY-01, BR-03 | Stated no payment deadline or grace period is specified; cited S1 | 44.07 / 920.39 ms |
| K16 | PL-01, BR-03, SC-02 | Declined the recipe question despite receiving irrelevant billing text | 55.93 / 1063.04 ms |

The policy-gap answer was: “The billing simulation does not specify a payment deadline or grace period [S1]. Therefore, the available billing documentation is insufficient to answer this question.” No unsupported business rule was observed in this run. K01's concluding sentence shortened the prerequisites, although its earlier numbered list included all four checks. K16 mentioned bare source labels in parentheses rather than the requested bracketed citation format; the simple citation parser records bracketed references only. No unknown bracketed citation IDs were returned. Every retrieved entry fit, so these runs did not exercise budget omissions; deterministic tests cover those paths.

These are three qualitative smoke observations, not an automated generation benchmark. Scores, complete supplied context, exact answers, expected facts, and timings are preserved in the generated report. The initial query included startup/model-loading overhead and should not be compared as a steady-state latency measurement.

### Generation evaluation (Phase 06.2)

Each answer is generated once with `RagService`, saved, and evaluated with a separate judge prompt. The judge receives the original question, captured answer, **actual supplied context**, source mapping, required facts, forbidden claims, and expected answerability. It does not retrieve its own evidence or regenerate the answer. The golden annotations are unchanged.

```mermaid
flowchart LR
    Golden[Golden case] --> Rag[Existing RagService]
    Rag --> Capture[Save RagAnswer once]
    Golden --> Input[Structured judge input]
    Capture --> Input
    Input --> Judge[Separate prompt / existing local ChatClient / JSON schema]
    Judge --> Validate[Validate fields / indices / labels / score consistency]
    Validate --> Arithmetic[Java ratios / undefined handling]
    Arithmetic --> Report[Per-case results / category averages / errors]
    Capture --> Manual[Manual review of K01 K13 K15 K16]
```

The implementation stays in the test-side evaluation package:

| Class / method | Responsibility |
| --- | --- |
| GenerationEvaluation | Golden/judge/result records, deterministic citation validity, ratio calculation, metric-specific macro averages |
| GenerationJudge.judge | Build separate instructions, request native Ollama JSON-schema output, parse and validate one judge response |
| GenerationEvaluationReport.write | JSON/Markdown with exact captured input, output, decisions, explanations, missing facts, errors, and timings |
| GenerationEvaluationTest | Mocked judge protocol, arithmetic, undefined scores, citation checks, and failure handling |
| GenerationEvaluationExperimentTest | Opt-in all-16 baseline, read-only database transaction, incremental report capture, no indexing |

Recommended reading order: GenerationEvaluation → GenerationJudge → GenerationEvaluationTest → GenerationEvaluationExperimentTest → GenerationEvaluationReport. Compare the Python companion for the arithmetic before inspecting the Java orchestration.

#### Metrics and undefined values

| Metric | Meaning / calculation | Decision source |
| --- | --- | --- |
| Answer Correctness | Score in [0,1] for agreement with required facts, forbidden claims, question, and expected answerability | Subjective LLM judgment |
| Faithfulness / Groundedness | Supported atomic factual claims / all extracted factual claims; unsupported and contradicted claims count in denominator | LLM claim extraction/classification; Java division |
| Answer Completeness | Semantically covered required-fact annotations / all required-fact annotations | LLM matching; Java division |
| Answer Relevance | Score in [0,1] for responsiveness; an appropriate refusal can be relevant | Subjective LLM judgment |
| Abstention Accuracy | Whether judged abstention matches the annotation: answerable expects an answer, documented_gap/out_of_scope expect withholding unavailable information | LLM abstention detection; Java comparison |
| Citation Validity | Valid distinct bracketed source labels / all distinct bracketed labels in the answer | Deterministic, reuses RagAnswer's existing ID checks |
| Citation Support | Supported citation/claim links / evaluated links, using the source actually cited | LLM semantic decisions; Java division |

Required facts are **annotation entries**, not uniformly sized atomic facts. For example, K01's “The plan must be configured and the customer must exist” is one entry requiring both conjuncts. Partial expression of that entry is missing, not half-covered. Faithfulness uses atomic assertions extracted from the answer instead: a fact can match the golden answer but still be unsupported by this particular supplied context.

The judge returns per-fact covered/missing decisions, supported/unsupported/contradicted claims with exact answer fragments and source IDs, per-forbidden-claim decisions, abstention status, citation/claim checks, scores, and short explanations. Java checks indices cover every annotation once, claim fragments occur in the captured answer, evidence IDs exist in the supplied context, every bracketed citation receives a support decision, and ratio scores agree with decisions (0.011 tolerance for rounded judge scores). Java computes the final fractions exactly from the validated decisions.

No factual claims means undefined faithfulness; no required facts means undefined completeness; no bracketed citations means undefined citation validity/support. These become JSON null / n/a, not perfect scores. Missing citations are not measured as a separate citation-completeness metric. Errors and undefined metrics are excluded from each metric's mean with explicit defined/undefined denominators. Each defined case has equal weight; this is a macro mean, not a pooled claim-level average. Expected answerability describes the annotated question: a prudent refusal caused by missing retrieved context can fail abstention accuracy without being a hallucination.

Unknown citations can have zero validity and unsupported links in a valid evaluation. Invalid JSON, absent fields, inconsistent scores, missing decisions, fabricated claim fragments, and model failures are **evaluation errors**, not low semantic scores. Raw responses and exact prompts are retained. The judge makes no repair call. A judge failure does not invalidate a deterministic citation-validity calculation. Generation failures are recorded separately and have no semantic scores.

#### Running and inspecting the experiment

Use the existing database credentials from Getting Started and the already indexed corpus. Baseline: section chunks, nomic-embed-text, llama3.1:8b, Top-K 3, no similarity threshold, temperature 0. Generation uses num_ctx 8192 / num_predict 512; judging uses the same model with a separate prompt and native JSON schema, num_ctx 8192 / num_predict 3072. No dependencies or evaluation frameworks are added.

```powershell
mvn -Dtest=GenerationEvaluationTest test
$env:RUN_GENERATION_EVALUATION = 'true'
mvn -Dtest=GenerationEvaluationExperimentTest test
Remove-Item Env:RUN_GENERATION_EVALUATION
```

Windows Git Bash: `RUN_GENERATION_EVALUATION=true mvn -Dtest=GenerationEvaluationExperimentTest test`.

Reports are under `target/rag-experiments/generation-evaluation/`: generation-evaluation.json / .md, per-case captured answers, judge-input JSON, and the output schema. The result retains the raw judge output and complete system/user prompts. The live test verifies unchanged corpus hash and row count. The test completing successfully means the experiment executed and recorded outcomes, not that every answer or judgment was correct; inspect error counts and denominators.

Static Python learning aid:

```powershell
python experiments/06-generation-evaluation/learning_example.py
```

It demonstrates completeness 1/2, faithfulness 1/2, a simple substring forbidden-claim rule, structured judge input/output, and aggregation excluding None. The semantic labels are explicitly hand-written examples, not model results. The substring rule is deliberately naive: it misses paraphrases and mishandles negation/quotations. Java uses judge semantics for forbidden-claim detection. Python remains outside Maven and the production runtime.

#### Known judge limitations

Using the same model for generation and evaluation is inexpensive locally but can share factual blind spots, show self-preference, overestimate correctness, or misread negation. A separate prompt does not make the models independent. JSON validation verifies protocol consistency, not truth; claim extraction can omit assertions or fail to split compound claims, and citation-link extraction can miss associations. Exact-fragment checks establish traceability only. Correctness/relevance scores are uncalibrated subjective values. Temperature zero does not guarantee reproducible scores across model/runtime versions. The small development dataset and coarse annotations limit any conclusion. Manual review remains necessary and is kept separate from judge scores.

#### Actual generation-evaluation run

All 16 answers were captured once, then judged once. There were **zero generation failures, two accepted judgments (K12 and K16), and 14 judge-validation errors**. The indexed corpus remained at 13 rows with an unchanged fingerprint. These results diagnose judge reliability; they do not imply that 14 generated answers were wrong.

| Metric | Mean over defined cases | Defined / total |
| --- | ---: | ---: |
| Answer Correctness | 0.7500 | 2 / 16 |
| Faithfulness | 1.0000 | 1 / 16 |
| Answer Completeness | 1.0000 | 2 / 16 |
| Answer Relevance | 1.0000 | 2 / 16 |
| Abstention Accuracy | 1.0000 | 2 / 16 |
| Citation Validity (deterministic) | 1.0000 | 14 / 16 |
| Citation Support | 1.0000 | 1 / 16 |

These are **not reliable full-dataset semantic quality estimates**: the eligible semantic subset is tiny and nonrandom. The answerable group had one accepted judgment out of 12 (K12, correctness 0.5); the documented-gap group had zero out of three; the out-of-scope group had one out of one (K16, correctness 1.0). Category tables in the reports retain each metric's denominator. The two answers without bracketed citations have undefined citation validity, not zero or perfect validity.

The 14 failures comprised six invalid/non-verbatim or duplicate claim fragments, three missing forbidden-claim decision lists, one invalid fact index, one invalid metric value, one inconsistent ratio/undefined score, one missing citation-support decision list, and one non-verbatim citation fragment. Positive raw scores from these rejected responses are retained for diagnosis but excluded from semantic averages.

Across all 16 cases, mean measured retrieval was 168.61 ms, generation 1891.64 ms, and judging 10183.99 ms. Timings include startup/HTTP overhead; judge time includes output validation. The live Maven test passed because it executed and recorded all outcomes and verified database preservation—not because every judge response was accepted. Deterministic regression results: 130 reported, 113 passed, 17 external-service tests skipped, zero failures/errors.

Manual inspection of saved K01/K13/K15/K16 is in `target/rag-experiments/generation-evaluation/manual-review.md`. This is assistant-performed inspection, not an independent human-rater study, and does not alter automatic scores:

- K01 lists the required eligibility checks and cites their source; the judge invents an extra fact index and misattributes a customer-status rule to the answer.
- K13 correctly withholds a payment deadline; the judge omits forbidden-claim decisions, invents a claim about real providers, and overlooks [S1].
- K15 withholds proration policy using CL-02's explicit warning, despite missing SC-01 in retrieval. The judge confuses annotation count and changes claim text; the response is rejected.
- K16 declines the recipe question appropriately. Its judgment is accepted, with undefined grounding/citation metrics under the returned no-claims/no-citations decisions.

No prompt, annotations, or validation rules were retuned during that original v1 run to turn rejected responses into accepted scores. Structured output guarantees JSON shape more effectively than reliable semantic judgment. The separate simplified replays below change the protocol explicitly while preserving these original results.

#### Phase 06.2b — Judge Reliability (saved-answer replay, protocol v3)

The simplified protocol addresses the failures without generating new answers. The original GenerationJudge, experiment, reports, and per-case answer files remain available. `SavedGenerationReevaluationTest` loads those captures and calls only `SimplifiedGenerationJudge`; generation/retrieval/DataSource beans are absent. It needs local Ollama but **no PostgreSQL connection or database credentials**. V1, v2, and v3 identify judge protocol revisions within this study; Phase 06.3 continues to analyze the original v1 outcomes separately.

Changes to the model's task:

- Return semantic decisions, a response category, and only the two subjective scores (correctness and relevance). Java calculates completeness, faithfulness, abstention accuracy, citation validity, citation support, and undefined values. The model no longer duplicates that arithmetic.
- Required facts use fixed F0/F1/etc. keys; forbidden claims use separate X0/X1/etc. keys. A per-case schema and Java validation require exactly those keys, preventing missing/extra annotation indices.
- Original nonblank answer lines receive A1/A2/etc. anchors. Claims can be short paraphrases attached to those units, avoiding brittle exact-quotation copying. The output has a required map entry for every unit, with a nonempty list of factual/non-factual decisions; multiple atomic claims in a unit remain possible.
- Response categories distinguish a substantive answer from policy_unspecified, insufficient_context, and out_of_scope. Java maps the latter three to abstention. This makes withholding an unspecified policy explicit even when the response explains that limitation substantively.
- Schema alternatives require nonempty evidence IDs for supported/contradicted claims and no evidence IDs for non-factual entries. These are existing validation requirements moved into the output schema, not automatic evidence assignment by Java.
- Evidence IDs and citation labels are constrained to the saved input. Unknown IDs, missing unit/citation coverage, duplicate decisions, malformed JSON, null/wrong-type decisions, and model failures still produce errors. There is no repair call or automatic score substitution.

Metric arithmetic and annotation granularity are unchanged. Citation support still counts the judge's proposed citation/claim links, not every retrieved source. Extraction may change with the prompt, so comparisons are not paired accuracy measurements. Removing exact-quote validation is an explicit tradeoff: valid anchors show which answer text a decision refers to, but Java does not prove that the paraphrase faithfully represents it or that every atomic assertion was extracted. Structural acceptance must be distinguished from semantic quality.

New code reading order: `SimplifiedGenerationJudge` (input, schema, decisions) → `SavedGenerationAnswers` (capture verification) → `SimplifiedGenerationJudgeTest` / `SavedGenerationAnswersTest` → `SavedGenerationReevaluationTest` (replay and comparison). Existing metric/report classes are reused by converting validated v3 decisions into the same result records. Original retrieval/generation times in replay reports are historical; only judge latency is newly measured.

```powershell
mvn '-Dtest=SimplifiedGenerationJudgeTest,SavedGenerationAnswersTest' test
$env:RUN_SAVED_GENERATION_REEVALUATION = 'true'
mvn -Dtest=SavedGenerationReevaluationTest test
Remove-Item Env:RUN_SAVED_GENERATION_REEVALUATION
```

Windows Git Bash: `RUN_SAVED_GENERATION_REEVALUATION=true mvn -Dtest=SavedGenerationReevaluationTest test`.

The default input is `target/rag-experiments/generation-evaluation/generation-evaluation.json`. Set `RAG_SAVED_EVALUATION` to another preserved report if needed; its matching per-case answer files must be alongside it. Missing or inconsistent saved inputs fail explicitly, with no fallback generation. SHA-256 checks protect all original capture files before and after replay. Output is written separately under `target/rag-experiments/generation-evaluation-v3/`, including full JSON/Markdown reports, per-case schemas/inputs, and `comparison.json` / `comparison.md`. The first simplified replay is retained under `generation-evaluation-v2/`. Do not run `mvn clean` before replay unless those ignored captures have been backed up.

Keep raw runtime reports, captured answers, contexts, judge prompts/responses, and local configuration out of the implementation commit. For local preservation, copy reports outside `target` into a directory excluded through `.git/info/exclude`, verify file hashes, and retain a snapshot of staged/unstaged/untracked work before switching branches. Only implementation, mocked-response tests, and aggregate findings belong in this Phase 06.2b change.

Observed protocol acceptance on the same saved answers:

| Protocol | Accepted | Rejected | Notes |
| --- | ---: | ---: | --- |
| Original v1 | 2/16 | 14 | Duplicate arithmetic, exact-copy requirements, annotation drift |
| Simplified pilot v2 | 10/16 | 6 | Arithmetic/copy failures reduced; missing unit decisions and evidence remained |
| Final simplified v3 | 13/16 | 3 | Fixed unit keys, response categories, evidence constraints in schema |

V3 accepted 9/12 answerable cases, all three policy-gap cases, and the out-of-scope case. K01, K07, and K08 remain rejected for mixing factual and non-factual decisions within a unit that should be classified consistently. These remain errors, not low scores. Each replay makes one judge call per saved answer, without automatic retries. Both replay directories and the original run are retained; there were no new answer-generation calls in either replay.

The accepted-subset v3 means are correctness 0.9692 (13 defined), faithfulness 0.8333 (13), completeness 0.9615 (13), relevance 0.9846 (13), abstention accuracy 0.5385 (13), deterministic citation validity 1.0 (14), and citation support 0.9545 (11). The denominators and model-extracted claim sets changed, so these numbers must not be interpreted as an improvement in the saved answers themselves. Mean judge latency was 4097.67 ms versus 10183.99 ms originally; this is an observation with warm-model/runtime effects and a shorter output budget, not a controlled performance benchmark.

Manual replay review is in `target/rag-experiments/generation-evaluation-v3/manual-review.md`. K13 now correctly receives policy_unspecified, with all annotated facts/forbidden-claim decisions present. K15 still receives answer despite explicitly withholding an unspecified policy, producing an incorrect abstention result. Other accepted cases still show doubtful claim extraction or response categorization. This work improves **protocol reliability**, not proven semantic accuracy or judge independence. No annotations or saved answers were changed to improve scores.

Finalization verification on `feature/judge-reliability`, based on the latest merged Phase 06.3 `main`: the deterministic regression suite passed with 147 passed, 20 skipped, zero failures/errors, including 11 SimplifiedGenerationJudgeTest cases and three SavedGenerationAnswersTest cases. All live experiment flags were disabled. No new replay/model calls were made; the acceptance rates above describe the preserved earlier captures. The saved-capture loader and its tests are already on `main` and are reused rather than duplicated. Finalization changes documentation only; the restored judge implementation and tests retain their existing behavior.

### Phase 06.3 — End-to-end evaluation

Component evaluation isolates questions such as "Did retrieval return annotated sections?" or "Is this answer grounded in its supplied context?" End-to-end analysis connects those observations for the **same pipeline execution**. It helps locate possible causes without treating correlation or a section label as causal proof.

```mermaid
flowchart LR
    Q[Golden question] --> R[RetrievalService: ranked chunks]
    R --> C[ContextBuilder: supplied and omitted chunks]
    C --> G[RagService: generated answer]
    G --> A[RagAnswer: one captured trace]
    A --> RM[RetrievalEvaluation / RetrievalMetrics]
    A --> CM[ContextEvaluation: label accounting]
    A --> J[Existing GenerationJudge: semantic decisions]
    RM --> F[FailureAnalyzer]
    CM --> F
    J --> GM[GenerationEvaluation: scores]
    GM --> F
    F --> Report[EndToEndEvaluationReport: JSON / Markdown]
```

In offline mode, R/C/G/J already happened in Phase 06.2: only the saved observations are read. The original v1 judge outcomes stay paired with their answers. Later v2/v3 judge-reliability reports are preserved separately and are **not substituted** in this baseline. No retrieval results from Phase 06.1 are joined to unrelated Phase 06.2 generation calls. Live mode passes the same newly captured RagAnswer to the existing judge and deterministic evaluators, once per question; it never re-retrieves for scoring.

Definitions use distinct section-ID sets E (expected), R (retrieved), and C (supplied):

| Observation | Definition |
| --- | --- |
| Retrieval section recall | size(E ∩ R) / size(E), reusing RetrievalMetrics |
| Context section coverage | size(E ∩ C) / size(E) |
| Missing at retrieval | E minus R |
| Retrieved but omitted | (E ∩ R) minus C |
| Missing from context | E minus C |
| Omitted chunk IDs | Actual ContextBuilder output; omitting a duplicate-section chunk need not lose a section |

Empty E makes section scores undefined (`null`), including K16. Missing partial traces also make unavailable metrics undefined, rather than fabricating a retrieval miss. Other retrieval and generation metrics retain Phase 06.1/06.2 definitions and per-metric denominators. Averages are macro averages over defined cases. **Section-label coverage does not guarantee complete semantic evidence**, and missing annotations can coexist with sufficient alternative evidence.

The small evaluation modules remain under `src/test/java/com/mika/jchatmind/rag/evaluation/`, following existing experiment conventions; no runtime service or dependency was added:

| Class / entry point | Responsibility |
| --- | --- |
| ContextEvaluation.evaluate | Account for expected, retrieved, supplied, and omitted labels; verify captured source/chunk provenance, partition, and prompt/context consistency |
| EndToEndEvaluation.evaluate | Reuse RetrievalEvaluation and GenerationEvaluation on one CaseResult; suppress semantic scores for invalid judges/traces |
| FailureAnalyzer.analyze | Produce multiple evidence-backed diagnostic labels with confidence and explanations |
| EndToEndEvaluationReport.build / write | Reuse component aggregates; add coverage denominators, diagnostic counts, and per-case JSON/Markdown |
| EndToEndEvaluation.capture | One generation attempt, then judge the exact same answer instance; keep model/validation errors separate |
| EndToEndEvaluationExperimentTest | Offline analysis using SavedGenerationAnswers; verify all 16 unchanged annotations and original file hashes |
| EndToEndLiveEvaluationTest | Explicit opt-in execution using the existing corpus and frozen GenerationJudge; verify corpus count/fingerprint without indexing |

Diagnostic labels include RETRIEVAL_LABEL_MISS, CONTEXT_EVIDENCE_LOSS, GENERATION_FAILURE, UNSUPPORTED_GENERATION, GENERATION_QUALITY_CONCERN, INCORRECT_ABSTENTION, SUCCESSFUL_ABSTENTION, EVALUATION_FAILURE, UNKNOWN, and NO_ISSUE_DETECTED. They are **not disjoint answer-failure counts**. Mechanical pipeline/schema failures are confirmed observations. Missing-label causal attribution and all judge-dependent conclusions are suspected and require inspection. A correctness score below 1 is only a review signal, not a calibrated binary-failure threshold. Invalid judge output produces EVALUATION_FAILURE plus UNKNOWN answer quality, while independent label observations remain available. No issue detected does not prove correctness. A failed RagService call exposes no partial trace, so its internal failing stage remains unknown.

#### Manual commands

```powershell
# Pure static scenarios A-G, error handling, provenance, aggregation and report checks.
mvn -Dtest=EndToEndEvaluationTest test

# Offline: requires existing local captures; no Spring context, models or database.
$env:RUN_END_TO_END_OFFLINE = 'true'
mvn -Dtest=EndToEndEvaluationExperimentTest test
Remove-Item Env:RUN_END_TO_END_OFFLINE

python experiments/06-end-to-end-evaluation/learning_example.py
```

Git Bash: `RUN_END_TO_END_OFFLINE=true mvn -Dtest=EndToEndEvaluationExperimentTest test`.

The default input is `target/rag-experiments/generation-evaluation/generation-evaluation.json`, with matching K01–K16 answer files alongside it. `RAG_END_TO_END_INPUT` can select an equivalent original baseline capture with the same annotations and documented Top-K=3. Missing/mismatched captures fail explicitly with **no live fallback**. Output is `target/rag-experiments/end-to-end-evaluation/offline/end-to-end-evaluation.json` / `.md`. Input hashes are retained in JSON and checked before/after; original Phase 06.2 files remain untouched. Back up these ignored target captures/reports before `mvn clean`.

Optional live mode makes new embedding, retrieval, generation and judge calls. It requires the already indexed PostgreSQL corpus, the existing `rag-pgvector` connection environment (including DB credentials), and both Ollama models. It was **not run for this phase** because all saved traces were sufficient:

```powershell
$env:RUN_END_TO_END_LIVE = 'true'
mvn -Dtest=EndToEndLiveEvaluationTest test
Remove-Item Env:RUN_END_TO_END_LIVE
```

Live output goes into a separate `target/rag-experiments/end-to-end-evaluation/live-<timestamp>/`, including newly captured answers and reusable GenerationEvaluationReport output. Read-only transaction plus before/after corpus count/fingerprint checks protect the existing corpus. This mode reuses original GenerationJudge v1 without changing its prompt or validation. Unit fixtures verify single-call/same-answer behavior; real live orchestration has not been exercised here.

#### Actual offline results

All 16 original traces passed consistency checks. New generation/judge/retrieval calls: **0**; database access: **none**. SHA-256 verification preserved all original capture files.

| Group | Cases | Retrieval recall | Context coverage | Defined / undefined | Valid original judges |
| --- | ---: | ---: | ---: | --- | ---: |
| All | 16 | 0.7667 | 0.7667 | 15 / 1 | 2 |
| Answerable | 12 | 0.7917 | 0.7917 | 12 / 0 | 1 |
| Documented gap | 3 | 0.6667 | 0.6667 | 3 / 0 | 0 |
| Out of scope | 1 | undefined | undefined | 0 / 1 | 1 |

RETRIEVAL_LABEL_MISS occurs for K02, K05, K06, K12, K15 (five cases). No chunk omissions, CONTEXT_EVIDENCE_LOSS, or generation-call failures occurred. There are 14 EVALUATION_FAILURE/UNKNOWN cases, one GENERATION_QUALITY_CONCERN (K12), and one judge-reported SUCCESSFUL_ABSTENTION (K16). No supported automatic finding of unsupported generation or incorrect abstention was produced; only two cases have validated semantic judgments, so zero detected issues in those categories is not evidence that all 16 answers were good. Generation averages retain their original small denominators: correctness 0.75 (2), faithfulness 1.0 (1), completeness/relevance/abstention 1.0 (2 each), citation support 1.0 (1). Deterministic citation validity is 1.0 (14); two cases have no bracketed labels.

Representative inspection is recorded separately in `target/rag-experiments/end-to-end-evaluation/offline/manual-review.md`. This is assistant-performed review, not independent human calibration, and does not alter automatic labels:

- K01: BR-02 is supplied and the answer lists all eligibility checks; judge validation fails, so automatic semantic quality remains unknown.
- K12: BR-02 is missing, but supplied SC-02 and BR-03 directly explain zero-invoice Completed runs. The answer gives that fact then unnecessarily claims insufficient documentation. The original validated judge assigns correctness 0.5 while declaring no abstention and full grounding. Label miss and generation concern coexist; no definitive retrieval cause follows.
- K13: SC-01 supports withholding a payment deadline. The answer does so, but the original judge omits decisions; it remains an evaluation failure rather than an incorrect answer.
- K15: SC-01 is absent; supplied CL-02 explicitly warns against inferring proration. The answer withholds the policy appropriately on manual inspection. Its invalid original judge prevents automatic semantic scoring.
- K16: Expected labels are empty, hence section scores undefined. The answer declines the recipe question, agreeing with the accepted judge's abstention. Grounding/citation scores remain undefined under that original extraction.

Tests demonstrate static scenarios A-G, alternative evidence, duplicate sections, inconsistent captures, null denominators, multiple labels, judge failures, and exact same-answer reuse. The Python companion prints the same concepts using hand-written labels, without external dependencies. Source reading order: ContextBuilder / RagAnswer → RetrievalMetrics → ContextEvaluation → existing GenerationEvaluation / GenerationJudge → FailureAnalyzer → EndToEndEvaluation → EndToEndEvaluationTest → offline runner and report → optional live runner.

Verification: all 20 new deterministic tests passed; the opt-in offline experiment passed separately for 16 cases. The regression command `mvn '-Dtest=*,!JChatMindV1Test,!LlmEvaluationTest' test` passed with 167 reported, 147 passed, 20 skipped, zero failures/errors. The two existing real-chat classes were excluded and opt-in flags were unset. An initial sandbox run stalled at Mockito initialization and was stopped; the successful rerun used the existing Maven escalation permission. The Python example executed all seven static scenarios. Live end-to-end execution remains unverified against actual services.

Limits: labels do not measure semantic evidence completeness; source-metadata/prompt consistency is trace validation rather than entailment. Same-model semantic judgments can be wrong even when structurally accepted. Original invalid judges limit automatic assessment to two cases; no overall RAG pass rate is claimed. Offline latency values are inherited, not newly measured. Judge improvements, dataset changes, and later RAG phases are outside Phase 06.3.

### Phase 07 / US-07.01 — Web API foundation

The review contract is [docs/api/openapi.yaml](docs/api/openapi.yaml), with definitions and Dashboard source mappings
in [docs/api/README.md](docs/api/README.md). Request/response DTOs, Bean Validation, request IDs and sanitized ProblemDetail
handling live under `com.mika.jchatmind.web`. Existing ChatClient, BillingAgent, RagService and evaluation code are reused
without changes. The only new dependency is Spring Boot's managed validation starter.

The six business endpoints are **contract-only** until US-07.02. MockMvc routes exist only in tests. No frontend,
status probe, report reader, evaluation execution or database indexing is implemented by this story. Dashboard metrics
distinguish live sources from historical artifacts and require null plus a reason for unavailable/undefined values.

Run the API boundary tests with `mvn '-Dtest=ApiRequestValidationTest,ApiResponseContractTest,ApiExceptionHandlerTest,OpenApiContractTest,ApiMvcConfigurationTest' test`.
The CI-safe test job includes all five API boundary/contract test classes.

## Current limitations and roadmap

- Exact search suits the small corpus; scalability is not evaluated.
- The section matcher targets the authored convention, not all Markdown syntax.
- Chunk IDs contain offsets. Source edits or LF/CRLF changes can change IDs; ingestion does not delete obsolete chunks. Model upgrades require explicit data/version management. Incompatible embeddings cannot share a primary-key chunk ID.
- Indexing batches the small corpus in memory. Incremental synchronization, background ingestion, retries, and schema migrations are not implemented.
- Knowledge describes a billing simulation and explicitly marks unsupported commercial policies. Specific live invoice values remain the Billing API's responsibility.
- Basic indexing, persistent vector retrieval, and basic RAG generation are implemented. The Billing Agent remains a separate workflow.
- Citation checks validate bracketed identifiers, not factual support, citation completeness, or policy correctness. Unknown IDs are reported without rewriting the model's answer. Grounding and document-instruction resistance rely on model behavior and require broader adversarial testing.
- Context packing preserves whole chunks but may omit all context if the first entry exceeds the budget. Character limits cannot guarantee model token limits. No automatic relevance classifier, retries, or output repair is implemented.
- Systematic label-based retrieval evaluation is implemented independently of generation, with category-specific reports and a small Top-K comparison.
- Initial generation evaluation with a structured local judge is implemented, including protocol/error validation and deterministic metric arithmetic. It is not a calibrated or independently validated quality benchmark.
- Planned: broader generation/claim/citation evaluation and human calibration, controlled chunking/retrieval experiments, advanced RAG (HNSW, Spring AI VectorStore, Qdrant, hybrid search, reranking), and agentic RAG. None is implemented by this phase.

Core code: `src/main/java/com/mika/jchatmind/`; tests mirror those packages. Knowledge: `src/main/resources/knowledge/billing/`. This remains a hands-on learning project, with core mechanisms visible in Java and SQL.
