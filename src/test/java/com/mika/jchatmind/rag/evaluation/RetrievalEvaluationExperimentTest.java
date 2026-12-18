package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.rag.EmbeddingConfiguration;
import com.mika.jchatmind.rag.PgVectorRepository;
import com.mika.jchatmind.rag.RetrievalOptions;
import com.mika.jchatmind.rag.RetrievalService;
import com.mika.jchatmind.rag.StoredChunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Read-only benchmark; calls only the existing embedding + SQL retrieval path. */
// A stray CLI environment variable must never trigger indexing or answering from this test.
@SpringBootTest(properties = "rag.command=false")
@ActiveProfiles("rag-pgvector")
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "RUN_RETRIEVAL_EVALUATION", matches = "true")
class RetrievalEvaluationExperimentTest {
    @Autowired RetrievalService retrieval;
    @Autowired PgVectorRepository repository;
    @Autowired EmbeddingConfiguration configuration;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean OllamaChatModel chatModel;

    @Test
    void evaluateWholeDatasetAndTopKPrefixes() throws Exception {
        List<Integer> ks = Arrays.stream(System.getenv().getOrDefault("RAG_EVAL_KS", "1,3,5").split(","))
                .map(String::strip).map(Integer::parseInt).distinct().sorted().toList();
        int maxK = ks.get(ks.size() - 1);
        if (ks.get(0) <= 0) throw new IllegalArgumentException("All evaluation K values must be positive");
        String thresholdText = System.getenv("RAG_EVAL_THRESHOLD");
        Double threshold = thresholdText == null || thresholdText.isBlank() ? null : Double.valueOf(thresholdText);
        String documentId = System.getenv("RAG_EVAL_DOCUMENT_ID");
        var options = new RetrievalOptions(maxK, threshold, documentId);
        byte[] dataset;
        try (var input = getClass().getResourceAsStream("/evaluation/rag-golden-dataset.json")) {
            assertNotNull(input);
            dataset = input.readAllBytes();
        }
        var cases = RetrievalEvaluation.loadDataset(new ByteArrayInputStream(dataset));
        long countBefore = repository.count();
        var snapshot = snapshot(documentId);
        assertFalse(snapshot.isEmpty(), "Index compatible corpus explicitly; evaluation never indexes");
        ObjectMapper mapper = new ObjectMapper();
        String corpusHash = sha256(mapper.writeValueAsBytes(snapshot));
        var indexedSections = snapshot.stream().flatMap(item -> item.embeddedChunk().chunk().sectionIds().stream()).distinct().toList();
        List<RetrievalEvaluation.QuestionResult> rows = new ArrayList<>();
        for (var testCase : cases) {
            long start = System.nanoTime();
            var ranking = retrieval.retrieve(testCase.question(), options);
            double elapsed = (System.nanoTime() - start) / 1_000_000.0;
            for (int k : ks) {
                rows.add(RetrievalEvaluation.evaluate(testCase, ranking, k, maxK, elapsed));
            }
        }
        assertEquals(countBefore, repository.count());
        assertEquals(corpusHash, sha256(mapper.writeValueAsBytes(snapshot(documentId))));
        verify(chatModel, never()).call(any(Prompt.class));
        LinkedHashMap<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("timestampUtc", Instant.now().toString());
        metadata.put("embeddingConfiguration", configuration);
        metadata.put("topKs", ks);
        metadata.put("similarityThreshold", threshold);
        metadata.put("documentFilter", documentId);
        metadata.put("measuredRequestK", maxK);
        metadata.put("measuredCalls", cases.size());
        metadata.put("latencyMethod", "One request per question at largest K in dataset order; smaller K metrics are derived, not timed");
        metadata.put("datasetSHA256", sha256(dataset));
        metadata.put("compatibleCorpusSHA256", corpusHash);
        metadata.put("matchingStoredChunks", snapshot.size());
        metadata.put("totalStoredChunksBeforeAndAfter", countBefore);
        metadata.put("expectedSectionsAbsentFromCorpus", cases.stream().flatMap(item -> item.expectedSections().stream())
                .distinct().filter(section -> !indexedSections.contains(section)).toList());
        metadata.put("postgresql", jdbc.queryForObject("SELECT version()", String.class));
        metadata.put("pgvector", jdbc.queryForObject("SELECT extversion FROM pg_extension WHERE extname = 'vector'", String.class));
        metadata.put("javaVersion", System.getProperty("java.version"));
        metadata.put("modelVersionCaveat", "Model tag is configured by name; pin unchanged model weights for cross-run comparisons");
        var report = RetrievalEvaluationReport.write(Path.of("target/rag-experiments/retrieval-evaluation"), metadata, rows, ks, maxK);
        report.summaries().forEach(System.out::println);
        report.latency().forEach(System.out::println);
    }

    private List<StoredChunk> snapshot(String documentId) {
        return repository.findByChunkingConfiguration(configuration.chunkingConfiguration()).stream()
                .filter(row -> row.configuration().equals(configuration))
                .filter(row -> documentId == null || row.embeddedChunk().chunk().documentId().equals(documentId)).toList();
    }

    private static String sha256(byte[] input) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
    }
}
