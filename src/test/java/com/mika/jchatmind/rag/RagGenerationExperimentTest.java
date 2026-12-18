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

/** Read-only retrieval plus real generation. Observations, not automated answer-quality metrics. */
@SpringBootTest(properties = {
        "spring.ai.ollama.chat.options.temperature=0",
        "spring.ai.ollama.chat.options.num-ctx=8192",
        "spring.ai.ollama.chat.options.num-predict=512"
})
@ActiveProfiles("rag-pgvector")
@EnabledIfEnvironmentVariable(named = "RUN_RAG_GENERATION_EXPERIMENT", matches = "true")
class RagGenerationExperimentTest {
    @Autowired RagService rag;
    @Autowired PgVectorRepository repository;

    @Test
    void observeAnswerablePolicyGapAndOutOfScopeQuestions() throws Exception {
        long countBefore = repository.count();
        assertTrue(countBefore > 0, "Index the knowledge base explicitly before running generation");
        Path output = Path.of("target/rag-experiments/generation");
        Files.createDirectories(output);
        ObjectMapper mapper = new ObjectMapper();
        StringBuilder report = new StringBuilder("# Basic RAG generation: real qualitative smoke experiment\n\n"
                + "Chat: llama3.1:8b; temperature=0; num_ctx=8192; num_predict=512.\n\n"
                + "Embeddings: nomic-embed-text; section chunks; top-K=3; no similarity threshold. "
                + "Context budget: 12000 UTF-16 characters including source envelopes, not tokens. "
                + "No indexing or database writes. Citations are checked for identifier validity, not entailment.\n\n");
        try (var input = getClass().getResourceAsStream("/evaluation/rag-golden-dataset.json")) {
            assertNotNull(input);
            for (var testCase : mapper.readTree(input)) {
                String id = testCase.get("id").asText();
                if (!List.of("K01", "K13", "K16").contains(id)) {
                    continue;
                }
                RagAnswer answer = rag.answer(testCase.get("question").asText(), new RetrievalOptions(3, null, null));
                assertFalse(answer.answer().isBlank());
                mapper.writerWithDefaultPrettyPrinter().writeValue(output.resolve(id + "-answer.json").toFile(), answer);
                Files.writeString(output.resolve(id + "-system.txt"), answer.prompt().system(), StandardCharsets.UTF_8);
                Files.writeString(output.resolve(id + "-user.txt"), answer.prompt().user(), StandardCharsets.UTF_8);
                report.append("## ").append(id).append(" — ").append(answer.question()).append("\n\n")
                        .append("Category: ").append(testCase.get("answerability").asText()).append("\n\n")
                        .append("Expected sections: ").append(testCase.get("expectedSections")).append("\n\n")
                        .append("Required facts / expected behavior: ").append(testCase.get("requiredFacts")).append("\n\n")
                        .append("Forbidden claims: ").append(testCase.get("forbiddenClaims")).append("\n\n");
                for (int i = 0; i < answer.retrievalResults().size(); i++) {
                    var result = answer.retrievalResults().get(i);
                    report.append(String.format(Locale.ROOT, "%d. %s | %s | %.8f%n", i + 1,
                            result.chunk().id(), result.chunk().sectionIds(), result.similarity()));
                }
                report.append("\nSupplied sources: ").append(answer.context().sources())
                        .append("\n\nOmitted chunks: ").append(answer.context().omittedChunkIds())
                        .append("\n\nSupplied context (complete):\n\n```text\n").append(answer.context().text())
                        .append("\n```\n\nActual answer:\n\n```text\n").append(answer.answer())
                        .append("\n```\n\nModel-cited sources: ").append(answer.citedSourceIds())
                        .append("; invalid identifiers: ").append(answer.invalidCitationIds())
                        .append("; generation skipped: ").append(answer.generationSkipped()).append("\n\n")
                        .append(String.format(Locale.ROOT, "Retrieval: %.2f ms; generation: %.2f ms.%n%n",
                                answer.retrievalMillis(), answer.generationMillis()));
                Files.writeString(output.resolve("generation-report.md"), report, StandardCharsets.UTF_8);
                System.out.printf(Locale.ROOT, "%s | retrieved=%d | context=%d chars | cited=%s | invalid=%s | retrieval=%.2f ms | generation=%.2f ms%n%s%n",
                        id, answer.retrievalResults().size(), answer.context().text().length(), answer.citedSourceIds(),
                        answer.invalidCitationIds(), answer.retrievalMillis(), answer.generationMillis(), answer.answer());
            }
        }
        assertEquals(countBefore, repository.count(), "Generation must not change stored chunks");
    }
}
