package com.mika.jchatmind.evaluation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AgentQualityReportTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldCalculateEvaluationMetrics() {

        List<AgentQualityResult> results = List.of(
                createResult("001", true, true),
                createResult("002", true, false),
                createResult("003", false, true),
                createResult("004", true, true)
        );

        String summary = AgentQualityReport.summarize(results);

        assertTrue(summary.contains(
                "Tool Accuracy: 75.00%"
        ));

        assertTrue(summary.contains(
                "Response Accuracy: 75.00%"
        ));

        assertTrue(summary.contains(
                "Overall Pass Rate: 50.00%"
        ));
    }

    @Test
    void shouldWriteCsvReport() throws Exception {

        Path report = tempDir.resolve("report.csv");

        AgentQualityReport.writeCsv(
                report,
                List.of(createResult("001", true, false))
        );

        assertTrue(Files.exists(report));

        String content = Files.readString(report);

        assertTrue(content.contains("testId"));
        assertTrue(content.contains("001"));
        assertTrue(content.contains("false"));
    }

    private AgentQualityResult createResult(
            String id,
            boolean toolPassed,
            boolean responsePassed
    ) {

        EvaluationResult toolResult = new EvaluationResult(
                id, toolPassed,
                toolPassed ? 1.0 : 0.0,
                "tool_selection", "Tool check"
        );

        EvaluationResult responseResult = new EvaluationResult(
                id, responsePassed,
                responsePassed ? 1.0 : 0.0,
                "response_accuracy", "Response check"
        );

        return new AgentQualityResult(
                id, toolResult, responseResult, "Test response", null
        );
    }
}