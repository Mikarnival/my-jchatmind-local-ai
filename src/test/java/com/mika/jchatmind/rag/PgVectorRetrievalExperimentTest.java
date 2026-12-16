package com.mika.jchatmind.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/** Explicit real ingestion into the configured database. Keeps indexed rows for later queries. */
@SpringBootTest
@ActiveProfiles("rag-pgvector")
@EnabledIfEnvironmentVariable(named = "RUN_RAG_RETRIEVAL_EXPERIMENT", matches = "true")
class PgVectorRetrievalExperimentTest {
    @Autowired IndexingService indexing;
    @Autowired RetrievalService retrieval;
    @Autowired PgVectorRepository repository;
    @Autowired EmbeddingConfiguration configuration;

    @Test
    void indexTwiceAndRetrieveGoldenQuestions() throws Exception {
        Path corpus = Path.of("src/main/resources/knowledge/billing");
        long before = repository.count();
        long start = System.nanoTime();
        var first = indexing.index(corpus);
        double indexingMs = elapsed(start);
        long afterFirst = repository.count();
        start = System.nanoTime();
        var repeated = indexing.index(corpus);
        double repeatedMs = elapsed(start);
        assertEquals(5, first.documents());
        assertEquals(13, first.chunks());
        assertEquals(768, first.dimensions());
        assertEquals(first, repeated);
        assertEquals(afterFirst, repository.count());
        StringBuilder report = new StringBuilder("# PostgreSQL exact retrieval experiment\n\n");
        report.append("Configuration: ").append(configuration).append("\n\n")
                .append("First ingestion: ").append(first).append("\n\n")
                .append("Repeated ingestion: ").append(repeated).append("\n\n")
                .append("Total rows before: ").append(before).append("; after first: ").append(afterFirst)
                .append("; after repeat: ").append(repository.count()).append("\n\n")
                .append(String.format(Locale.ROOT, "First ingestion: %.2f ms; repeated ingestion: %.2f ms.%n%n", indexingMs, repeatedMs))
                .append("Query time includes query embedding, HTTP, and PostgreSQL search. "
                        + "Threshold 0.65 is exploratory, not a calibrated relevance threshold. "
                        + "Expected sections are source labels, not ranking assertions.\n\n");
        try (var input = getClass().getResourceAsStream("/evaluation/rag-golden-dataset.json")) {
            assertNotNull(input);
            var cases = new ObjectMapper().readTree(input);
            for (var testCase : cases) {
                if (!List.of("K01", "K13", "K16").contains(testCase.get("id").asText())) {
                    continue;
                }
                for (Double threshold : new Double[]{null, 0.65}) {
                    var options = new RetrievalOptions(3, threshold, null);
                    start = System.nanoTime();
                    var results = retrieval.retrieve(testCase.get("question").asText(), options);
                    double queryMs = elapsed(start);
                    report.append("## ").append(testCase.get("id").asText()).append(" — ")
                            .append(testCase.get("question").asText()).append("\n\n")
                            .append("Expected sections: ").append(testCase.get("expectedSections"))
                            .append("; category: ").append(testCase.get("answerability").asText())
                            .append("; top-K: 3; threshold: ").append(threshold == null ? "none" : threshold)
                            .append(String.format(Locale.ROOT, "; elapsed: %.2f ms.%n%n", queryMs));
                    if (results.isEmpty()) {
                        report.append("No results.\n\n");
                    }
                    for (int i = 0; i < results.size(); i++) {
                        var result = results.get(i);
                        assertTrue(repository.findById(result.chunk().id()).isPresent());
                        String preview = result.chunk().content().replaceAll("\\s+", " ");
                        report.append(String.format(Locale.ROOT, "%d. `%s` | %s | %.8f%n%n%s%n%n", i + 1,
                                result.chunk().id(), result.chunk().sectionIds(), result.similarity(),
                                preview.substring(0, Math.min(160, preview.length()))));
                    }
                }
            }
        }
        Path output = Path.of("target/rag-experiments/pgvector-retrieval-report.md");
        Files.createDirectories(output.getParent());
        Files.writeString(output, report, StandardCharsets.UTF_8);
        System.out.println(report);
    }

    private static double elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000.0;
    }
}
