package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.rag.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;
import static org.junit.jupiter.api.Assertions.*;

class SavedGenerationAnswersTest {
    @TempDir Path directory;
    private final ObjectMapper mapper = new ObjectMapper();

    private Path fixture() throws Exception {
        String question = "Question";
        var context = new ContextBuilder(1000).build(List.of());
        var answer = new RagAnswer(question, "Saved answer", List.of(), context,
                new RagPromptBuilder().build(question, context), List.of(), List.of(), 1, 2, false);
        var testCase = new GoldenCase("K01", question, "billing", "answerable", List.of(), List.of(), List.of());
        var row = new CaseResult(testCase, answer, null, 3, new JudgeOutcome(null, "raw", "original error", 4, "system", "input"));
        Path report = directory.resolve("generation-evaluation.json");
        mapper.writeValue(report.toFile(), Map.of("cases", List.of(Map.of("result", row))));
        mapper.writeValue(directory.resolve("K01-answer.json").toFile(), answer);
        return report;
    }

    @Test
    void loadsExactSavedCaptureAndProtectsAllOriginalFiles() throws Exception {
        var capture = SavedGenerationAnswers.load(fixture());
        assertEquals("Saved answer", capture.cases().get(0).answer().answer());
        SavedGenerationAnswers.verifyUnchanged(capture);
        Files.writeString(directory.resolve("K01-answer.json"), "changed");
        assertThrows(IllegalStateException.class, () -> SavedGenerationAnswers.verifyUnchanged(capture));
    }

    @Test
    void refusesMismatchedAnswerFilesWithoutFallback() throws Exception {
        Path report = fixture();
        Files.writeString(directory.resolve("K01-answer.json"), "{}");
        assertThrows(IllegalArgumentException.class, () -> SavedGenerationAnswers.load(report));
    }

    @Test
    void missingSavedInputsFailAndOutputCannotOverwriteCapture() throws Exception {
        assertThrows(java.io.IOException.class, () -> SavedGenerationAnswers.load(directory.resolve("absent.json")));
        var capture = SavedGenerationAnswers.load(fixture());
        assertThrows(IllegalArgumentException.class, () -> SavedGenerationAnswers.requireSeparateOutput(capture, directory));
        assertThrows(IllegalArgumentException.class, () -> SavedGenerationAnswers.requireSeparateOutput(capture, directory.resolve("new")));
        assertDoesNotThrow(() -> SavedGenerationAnswers.requireSeparateOutput(capture, directory.resolveSibling("new-output")));
    }
}
