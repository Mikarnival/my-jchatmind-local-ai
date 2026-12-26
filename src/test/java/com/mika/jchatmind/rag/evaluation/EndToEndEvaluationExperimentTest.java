package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;
import static org.junit.jupiter.api.Assertions.*;

/** Plain JUnit: no Spring, database, embedding or chat client is created. Missing captures never trigger live calls. */
@EnabledIfEnvironmentVariable(named = "RUN_END_TO_END_OFFLINE", matches = "true")
class EndToEndEvaluationExperimentTest {
    @Test
    void analyzeAllSixteenOriginalCapturesOffline() throws Exception {
        Path input = Path.of(System.getenv().getOrDefault("RAG_END_TO_END_INPUT",
                "target/rag-experiments/generation-evaluation/generation-evaluation.json"));
        var capture = SavedGenerationAnswers.load(input);
        ObjectMapper mapper = new ObjectMapper();
        List<GoldenCase> golden;
        try (var stream = getClass().getResourceAsStream("/evaluation/rag-golden-dataset.json")) {
            assertNotNull(stream);
            golden = mapper.readValue(stream, new TypeReference<>() {});
        }
        assertEquals(16, golden.size());
        assertEquals(golden, capture.cases().stream().map(CaseResult::testCase).toList(),
                "Captured annotations must match the unchanged golden dataset; do not join unrelated runs");
        var originalConfiguration = mapper.readTree(Files.readAllBytes(input)).path("configuration");
        assertTrue(originalConfiguration.path("retrieval").asText().contains("Top-K=3"), "This baseline expects captured Top-K=3");
        Path output = Path.of("target/rag-experiments/end-to-end-evaluation/offline");
        SavedGenerationAnswers.requireSeparateOutput(capture, output);
        var configuration = new LinkedHashMap<String, Object>();
        configuration.put("mode", "offline; original Phase 06.2 pipeline captures and their original judge outcomes only");
        configuration.put("analysisTimestampUtc", Instant.now().toString());
        configuration.put("inputReport", input.toAbsolutePath().normalize().toString());
        configuration.put("originalConfiguration", originalConfiguration);
        configuration.put("inputFileSHA256", capture.originalFileHashes());
        configuration.put("newGenerationCalls", 0);
        configuration.put("newJudgeCalls", 0);
        configuration.put("newRetrievalCalls", 0);
        configuration.put("databaseAccess", false);
        configuration.put("requestedK", 3);
        configuration.put("judgeSelection", "Original v1 judgments; later v2/v3 reliability replays are preserved separately and not substituted");
        try {
            var report = EndToEndEvaluationReport.write(output, configuration, capture.cases(), 3);
            assertEquals(16, report.cases().size());
            assertTrue(report.cases().stream().allMatch(row -> row.traceError() == null), "Original traces must be consistent");
            System.out.println("Coverage: " + report.coverage());
            System.out.println("Diagnostic case counts: " + report.diagnosticCaseCounts());
        } finally {
            SavedGenerationAnswers.verifyUnchanged(capture);
        }
    }
}
