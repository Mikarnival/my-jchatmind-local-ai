package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.rag.RagService;
import com.mika.jchatmind.rag.RetrievalService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** No rag-pgvector profile: generation, retrieval and database beans are absent. */
@SpringBootTest(properties = "rag.command=false")
@ActiveProfiles("default")
@EnabledIfEnvironmentVariable(named = "RUN_SAVED_GENERATION_REEVALUATION", matches = "true")
class SavedGenerationReevaluationTest {
    @Autowired @Qualifier("llama3.1:8b") ChatClient chat;
    @Autowired ApplicationContext context;
    @MockitoSpyBean OllamaChatModel chatModel;

    @Test
    void rejudgeSavedAnswersWithoutGenerationRetrievalOrDatabaseAccess() throws Exception {
        assertTrue(context.getBeansOfType(RagService.class).isEmpty());
        assertTrue(context.getBeansOfType(RetrievalService.class).isEmpty());
        assertTrue(context.getBeansOfType(DataSource.class).isEmpty());
        var capture = SavedGenerationAnswers.load(Path.of(System.getenv().getOrDefault("RAG_SAVED_EVALUATION",
                "target/rag-experiments/generation-evaluation/generation-evaluation.json")));
        assertEquals(16, capture.cases().size());
        Path output = Path.of("target/rag-experiments/generation-evaluation-v3");
        SavedGenerationAnswers.requireSeparateOutput(capture, output);
        Files.createDirectories(output);
        ObjectMapper mapper = new ObjectMapper();
        var judge = new SimplifiedGenerationJudge(chat);
        List<CaseResult> results = new ArrayList<>();
        var configuration = new LinkedHashMap<String, Object>();
        configuration.put("protocol", "v3: fixed fact/forbidden/unit keys, response categories, decisions only; Java calculates ratios");
        configuration.put("timestampUtc", Instant.now().toString());
        configuration.put("inputDirectory", capture.directory().toString());
        configuration.put("originalFileSHA256", capture.originalFileHashes());
        configuration.put("generationCalls", 0);
        configuration.put("retrievalCalls", 0);
        configuration.put("databaseAccess", false);
        configuration.put("judge", "llama3.1:8b; temperature=0; num_ctx=8192; num_predict=2048; native per-case JSON schema");
        configuration.put("latencyNote", "Retrieval/generation durations are inherited from saved answers; only judge time is newly measured");
        configuration.put("comparisonCaveat", "Protocol acceptance is not semantic accuracy. Paraphrases anchored to answer units replace exact-quote validation.");
        for (CaseResult original : capture.cases()) {
            String id = original.testCase().id();
            var outcome = judge.judge(original.testCase(), original.answer());
            results.add(new CaseResult(original.testCase(), original.answer(), null, original.generationAttemptMillis(), outcome));
            mapper.writerWithDefaultPrettyPrinter().writeValue(output.resolve(id + "-schema.json").toFile(), judge.schema(original.testCase(), original.answer()));
            Files.writeString(output.resolve(id + "-judge-input.json"), outcome.userPrompt(), StandardCharsets.UTF_8);
            GenerationEvaluationReport.write(output, configuration, results);
            System.out.println(id + " | error=" + outcome.error() + " | metrics=" + metrics(results.get(results.size() - 1)));
        }
        verify(chatModel, times(16)).call(any(Prompt.class));
        SavedGenerationAnswers.verifyUnchanged(capture);
        writeComparison(output, capture.cases(), results, mapper);
    }

    private static void writeComparison(Path output, List<CaseResult> originals, List<CaseResult> revised, ObjectMapper mapper) throws Exception {
        var groups = List.of("all", "answerable", "documented_gap", "out_of_scope");
        var before = groups.stream().map(group -> aggregate(originals, group)).toList();
        var after = groups.stream().map(group -> aggregate(revised, group)).toList();
        mapper.writerWithDefaultPrettyPrinter().writeValue(output.resolve("comparison.json").toFile(),
                java.util.Map.of("v1", before, "v3", after));
        StringBuilder text = new StringBuilder("# Saved-answer judge comparison\n\n"
                + "The exact same saved answers, contexts and annotations were used. No new generation, retrieval, embeddings or SQL. "
                + "Original artifacts were SHA-256 checked before and after. No repair calls.\n\n"
                + "V3 removes LLM arithmetic and exact-quote copying. Per-case F/X/A keys prevent annotation/unit drift. Every original nonblank "
                + "answer line must have factual/non-factual decisions with an A-anchor. Semantic paraphrase fidelity is not proven by this check. "
                + "Citation/claim-link scoring and metric arithmetic are unchanged, but extraction can differ. Acceptance rates and quality scores "
                + "must not be conflated; the accepted subsets differ.\n\n"
                + "| Group | Cases | V1 accepted | V3 accepted |\n| --- | ---: | ---: | ---: |\n");
        for (int i = 0; i < before.size(); i++) {
            text.append(String.format(Locale.ROOT, "| %s | %d | %d | %d |%n", groups.get(i), before.get(i).cases(),
                    before.get(i).cases() - before.get(i).judgeErrors(), after.get(i).cases() - after.get(i).judgeErrors()));
        }
        text.append("\n## Per-case validation\n\n| ID | V1 error | V3 error |\n| --- | --- | --- |\n");
        for (int i = 0; i < originals.size(); i++) {
            text.append("| ").append(originals.get(i).testCase().id()).append(" | ")
                    .append(originals.get(i).judge().error()).append(" | ").append(revised.get(i).judge().error()).append(" |\n");
        }
        text.append("\n## Aggregate comparison\n\n| Metric | V1 mean (defined) | V3 mean (defined) |\n| --- | ---: | ---: |\n");
        for (int i = 0; i < METRICS.size(); i++) {
            var oldMetric = before.get(0).metrics().get(i);
            var newMetric = after.get(0).metrics().get(i);
            text.append(String.format(Locale.ROOT, "| %s | %s (%d) | %s (%d) |%n", METRICS.get(i),
                    oldMetric.mean(), oldMetric.definedCases(), newMetric.mean(), newMetric.definedCases()));
        }
        Files.writeString(output.resolve("comparison.md"), text, StandardCharsets.UTF_8);
    }
}
