# Experiment 01 — RAG baseline

Learn RAG through small Java, Spring Boot, Spring AI, Ollama, Maven, and JUnit experiments. Implement the core mechanisms manually before adopting higher-level RAG abstractions.

## Baseline and corpus

- Branch: `feature/rag-baseline`, created from `feature/llm-evaluation` at `74b88616586d89e69b42fa02471fdbdb8fa98199`. The starting checkout was main, which lacked the later billing and agent evaluation additions.
- Corpus: `src/main/resources/knowledge/billing/` (five English Markdown documents).
- Billing source revision: `893d633820e5a4a9199ebdde42eb049c80614c5e` in `Mikarnival/telecom-billing-playwright-tests`; immutable source links are included in each document.
- Dataset: `src/test/resources/evaluation/rag-golden-dataset.json`, outside the indexed corpus.

## Experiment phases

1. Prepare corpus and golden cases (this change).
2. Load Markdown documents, then implement chunking.
3. Generate embeddings and calculate cosine similarity manually.
4. Store vectors in memory and retrieve ranked evidence.
5. Generate answers using retrieved context and source references.
6. Evaluate retrieval and generation separately.
7. Change one experimental variable at a time.
8. Integrate with the existing Billing Agent and invoice tools.

## Research questions

- How do fixed-size and heading-aware chunks differ in evidence completeness?
- How do chunk size and overlap affect ranking, duplication, and context length?
- How does embedding choice affect closely related lifecycle, billing, and payment questions?
- How do top-k and similarity thresholds affect irrelevant questions and documented knowledge gaps?
- Does an answer fail because evidence was missed, or because generation misused correct evidence?

## Evaluation conventions

Section IDs such as BR-02 are stable relevance labels, independent of chunk boundaries. `expectedSections` lists all required evidence sections. Map retrieved chunks to these sections and deduplicate section hits; do not score source-link metadata alone as evidence. Count only the numbered level-two knowledge headings as sections.

Answerability values: `answerable` means supported behavior; `documented_gap` means retrieve the limitation and state that policy is unspecified; `out_of_scope` means no relevant billing evidence is expected. Required facts and forbidden claims are semantic criteria, not exact output strings. K16 has no relevant sections and must be excluded from recall denominators; report its rejection behavior separately.

Start with section Recall@k and first relevant rank. Evaluate generation once with correct supplied evidence and once with retrieved evidence. Review grounding and citations as well as facts; keyword matching alone cannot detect negation or unsupported additions. This initial 16-case dataset is a development set, not a held-out benchmark.

Record corpus/dataset version, chunk strategy/size/overlap and units, embedding model/version/dimension, top-k/threshold, generation model/settings, retrieved sections, and results for each run. Keep generated reports outside the corpus. Preserve existing regression tests and evaluation modules.

Preparation adds no RAG implementation or dependencies. Empty Java package directories are intentional and are not tracked by Git. Continue with document loading as the next small hands-on task; no commits or pushes are part of preparation.
