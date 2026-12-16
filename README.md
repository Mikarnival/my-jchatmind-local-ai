# JChatMind Local AI

JChatMind is a Java application and hands-on LLM Engineering / AI Quality Engineering project. It combines local LLM chat, conversation memory, a telecom Billing Agent with tool calling, evaluation datasets, and a manually implemented RAG foundation.

The current RAG workflow loads Markdown, chunks it, generates real embeddings, persists them in PostgreSQL, and retrieves evidence through native pgvector SQL. RAG answer generation and Billing Agent integration are future work.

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

Existing JChatMindV1Test and LlmEvaluationTest make real chat calls, so unfiltered `mvn test` requires Ollama and llama3.1:8b. Other external tests are opt-in through RUN_BILLING_INTEGRATION_TESTS, RUN_BILLING_AGENT_TESTS, RUN_AGENT_EVALUATION, RUN_EMBEDDING_EXPERIMENT, RUN_PGVECTOR_TESTS, and RUN_RAG_RETRIEVAL_EXPERIMENT. Keep these unset for the deterministic command.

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

### Evaluation datasets

`src/test/resources/evaluation/` contains general LLM facts, agent tool-selection cases, agent response-quality cases, and rag-golden-dataset.json (K01–K16). Agent quality evaluation writes `target/agent-evaluation/quality-report.csv`. Existing response evaluators use substring and currency checks; these are limited checks rather than semantic proof.

The RAG dataset contains 12 answerable cases, three documented policy gaps, and one out-of-scope question. Stable section IDs provide relevance labels independent of chunk boundaries. Golden answers are outside the indexed corpus. Comparing chunk sizes/overlap/section boundaries studies evidence retrieval; chunking statistics alone do not measure retrieval quality. Aggregate retrieval metrics and generation evaluation are not implemented yet.

### Observed local retrieval baseline

With nomic-embed-text, section chunks, and exact SQL search, ingestion loaded five documents, generated 13 chunks with 768 dimensions, and stored 13 rows. Repeating ingestion kept 13 rows. All queries used Top-K 3:

| Golden case | Expected section | Leading result without threshold | Cosine similarity | With threshold 0.65 |
| --- | --- | --- | ---: | --- |
| K01: Which contracts are billed? | BR-02 | BR-02 | 0.744095 | Three results retained |
| K13: How many days do I have to pay? | SC-01 | SC-01 | 0.644287 | No results; correct limitation section lost |
| K16: How do I bake sourdough? | None | PL-01 (irrelevant) | 0.473648 | No results |

Threshold 0.65 is exploratory, not calibrated. Top-K alone returns billing text for unrelated questions. High similarity is not proof of truth: the earlier real-vector experiment also produced high similarity for contradictory eligibility statements. These three queries are observations, not a held-out benchmark.

## Current limitations and roadmap

- Exact search suits the small corpus; scalability is not evaluated.
- The section matcher targets the authored convention, not all Markdown syntax.
- Chunk IDs contain offsets. Source edits or LF/CRLF changes can change IDs; ingestion does not delete obsolete chunks. Model upgrades require explicit data/version management. Incompatible embeddings cannot share a primary-key chunk ID.
- Indexing batches the small corpus in memory. Incremental synchronization, background ingestion, retries, and schema migrations are not implemented.
- Knowledge describes a billing simulation and explicitly marks unsupported commercial policies. Specific live invoice values remain the Billing API's responsibility.
- Planned: RAG answer generation, retrieval evaluation metrics, HNSW experiments, Spring AI VectorStore, Qdrant, hybrid search, reranking, and agentic RAG. None is implemented by this phase.

Core code: `src/main/java/com/mika/jchatmind/`; tests mirror those packages. Knowledge: `src/main/resources/knowledge/billing/`. This remains a hands-on learning project, with core mechanisms visible in Java and SQL.
