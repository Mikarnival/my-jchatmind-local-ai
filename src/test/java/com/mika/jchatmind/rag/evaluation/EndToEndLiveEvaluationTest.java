package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.rag.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;
import static org.junit.jupiter.api.Assertions.*;

/** Explicitly opt-in, read-only corpus access; output is isolated from original and offline reports. */
@SpringBootTest(properties = {"rag.command=false", "spring.ai.ollama.chat.options.temperature=0",
        "spring.ai.ollama.chat.options.num-ctx=8192", "spring.ai.ollama.chat.options.num-predict=512",
        "rag.generation.max-context-characters=12000"})
@ActiveProfiles("rag-pgvector")
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "RUN_END_TO_END_LIVE", matches = "true")
class EndToEndLiveEvaluationTest {
    @Autowired RagService rag;
    @Autowired PgVectorRepository repository;
    @Autowired EmbeddingConfiguration embedding;
    @Autowired @Qualifier("llama3.1:8b") ChatClient chat;

    @Test
    void evaluateEachNewAnswerOnceWithoutReindexing() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        byte[] dataset;
        try (var input = getClass().getResourceAsStream("/evaluation/rag-golden-dataset.json")) {
            assertNotNull(input);
            dataset = input.readAllBytes();
        }
        List<GoldenCase> golden = mapper.readValue(dataset, new TypeReference<>() {});
        assertEquals(16, golden.size());
        assertEquals(16, golden.stream().map(GoldenCase::id).distinct().count());
        long countBefore = repository.count();
        assertTrue(repository.count(embedding) > 0, "Use the existing compatible corpus; this test never indexes");
        String corpusHash = hash(mapper.writeValueAsBytes(repository.findByChunkingConfiguration("section")));
        String runId = Instant.now().toString().replace(':', '-');
        Path output = Path.of("target/rag-experiments/end-to-end-evaluation/live-" + runId);
        Files.createDirectories(output);
        var judge = new GenerationJudge(chat); // Reuse the frozen baseline protocol; no judge redesign in Phase 06.3.
        var configuration = new LinkedHashMap<String, Object>();
        configuration.put("mode", "live; one new RagAnswer per case reused for all evaluations");
        configuration.put("timestampUtc", Instant.now().toString());
        configuration.put("embedding", embedding);
        configuration.put("generator", "llama3.1:8b; temperature=0; num_ctx=8192; num_predict=512");
        configuration.put("judge", "Existing GenerationJudge v1; llama3.1:8b; temperature=0; num_ctx=8192; num_predict=3072");
        configuration.put("retrieval", "section chunks; Top-K=3; no similarity threshold");
        configuration.put("contextLimitCharacters", 12000);
        configuration.put("datasetSHA256", hash(dataset));
        configuration.put("corpusSHA256", corpusHash);
        configuration.put("storedRowsBeforeAndAfter", countBefore);
        List<CaseResult> captured = new ArrayList<>();
        try {
            for (var testCase : golden) {
                var result = EndToEndEvaluation.capture(testCase,
                        test -> {
                            var answer = rag.answer(test.question(), new RetrievalOptions(3, null, null));
                            // Persist before judging; all checks below observe this same answer object.
                            try {
                                mapper.writerWithDefaultPrettyPrinter().writeValue(output.resolve(test.id() + "-answer.json").toFile(), answer);
                            } catch (java.io.IOException failure) {
                                throw new java.io.UncheckedIOException(failure);
                            }
                            return answer;
                        }, judge::judge);
                captured.add(result);
                GenerationEvaluationReport.write(output, configuration, captured);
                EndToEndEvaluationReport.write(output, configuration, captured, 3);
            }
        } finally {
            assertEquals(countBefore, repository.count());
            assertEquals(corpusHash, hash(mapper.writeValueAsBytes(repository.findByChunkingConfiguration("section"))));
        }
        assertEquals(16, captured.size());
    }

    private static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
