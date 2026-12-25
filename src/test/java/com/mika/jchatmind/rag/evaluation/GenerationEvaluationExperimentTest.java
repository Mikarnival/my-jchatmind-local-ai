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

import java.nio.charset.StandardCharsets;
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

@SpringBootTest(properties = {"rag.command=false", "spring.ai.ollama.chat.options.temperature=0",
        "spring.ai.ollama.chat.options.num-ctx=8192", "spring.ai.ollama.chat.options.num-predict=512",
        "rag.generation.max-context-characters=12000"})
@ActiveProfiles("rag-pgvector")
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "RUN_GENERATION_EVALUATION", matches = "true")
class GenerationEvaluationExperimentTest {
    @Autowired RagService rag;
    @Autowired PgVectorRepository repository;
    @Autowired EmbeddingConfiguration embeddingConfiguration;
    @Autowired @Qualifier("llama3.1:8b") ChatClient chat;

    @Test
    void generateOnceThenJudgeTheCapturedAnswerForEveryCase() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        byte[] dataset;
        try (var input = getClass().getResourceAsStream("/evaluation/rag-golden-dataset.json")) {
            assertNotNull(input);
            dataset = input.readAllBytes();
        }
        List<GoldenCase> cases = mapper.readValue(dataset, new TypeReference<>() {});
        assertEquals(16, cases.size());
        assertEquals(16, cases.stream().map(GoldenCase::id).distinct().count());
        long countBefore = repository.count();
        String corpusHash = corpusHash(mapper);
        assertTrue(countBefore > 0, "Use the existing corpus; this experiment never indexes");
        Path output = Path.of("target/rag-experiments/generation-evaluation");
        Files.createDirectories(output);
        var judge = new GenerationJudge(chat);
        mapper.writerWithDefaultPrettyPrinter().writeValue(output.resolve("judge-schema.json").toFile(), judge.schema());
        List<CaseResult> results = new ArrayList<>();
        var configuration = new LinkedHashMap<String, Object>();
        configuration.put("timestampUtc", Instant.now().toString());
        configuration.put("embedding", embeddingConfiguration);
        configuration.put("generator", "llama3.1:8b; temperature=0; num_ctx=8192; num_predict=512");
        configuration.put("judge", "same llama3.1:8b; separate prompt; JSON schema; temperature=0; num_ctx=8192; num_predict=3072");
        configuration.put("contextLimitCharacters", 12000);
        configuration.put("retrieval", "section chunks; Top-K=3; no similarity threshold; search_query prefix");
        configuration.put("datasetSHA256", sha256(dataset));
        configuration.put("corpusSHA256", corpusHash);
        configuration.put("storedRowsBeforeAndAfter", countBefore);
        configuration.put("protocol", "One generation and one judge call per successful answer; no repair calls; errors are not low scores");
        for (GoldenCase testCase : cases) {
            RagAnswer answer = null;
            String generationError = null;
            long start = System.nanoTime();
            try {
                answer = rag.answer(testCase.question(), new RetrievalOptions(3, null, null));
            } catch (Exception failure) {
                generationError = failure.getClass().getSimpleName() + ": " + failure.getMessage();
            }
            double attemptMillis = (System.nanoTime() - start) / 1_000_000.0;
            if (answer != null) {
                // Persist the immutable observation BEFORE judging. Never regenerate to improve a score.
                mapper.writerWithDefaultPrettyPrinter().writeValue(output.resolve(testCase.id() + "-answer.json").toFile(), answer);
            }
            var outcome = answer == null ? null : judge.judge(testCase, answer);
            if (outcome != null) {
                Files.writeString(output.resolve(testCase.id() + "-judge-input.json"), outcome.userPrompt(), StandardCharsets.UTF_8);
            }
            results.add(new CaseResult(testCase, answer, generationError, attemptMillis, outcome));
            GenerationEvaluationReport.write(output, configuration, results);
            System.out.println(testCase.id() + " | generationError=" + generationError + " | judgeError="
                    + (outcome == null ? "not attempted" : outcome.error()) + " | metrics=" + metrics(results.get(results.size() - 1)));
        }
        assertEquals(countBefore, repository.count());
        assertEquals(corpusHash, corpusHash(mapper));
        assertEquals(16, results.size());
        List.of("all", "answerable", "documented_gap", "out_of_scope")
                .forEach(group -> System.out.println(aggregate(results, group)));
    }

    private String corpusHash(ObjectMapper mapper) throws Exception {
        return sha256(mapper.writeValueAsBytes(repository.findByChunkingConfiguration("section")));
    }

    private static String sha256(byte[] input) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
    }
}
