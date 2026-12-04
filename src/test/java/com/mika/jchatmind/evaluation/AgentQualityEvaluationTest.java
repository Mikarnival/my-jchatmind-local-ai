package com.mika.jchatmind.evaluation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.billing.BillingAgent;
import com.mika.jchatmind.billing.InvoiceTool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(
        named = "RUN_AGENT_EVALUATION",
        matches = "true"
)
class AgentQualityEvaluationTest {

    @Autowired
    private BillingAgent billingAgent;

    @MockitoSpyBean
    private InvoiceTool invoiceTool;

    private final ToolSelectionEvaluator toolEvaluator =
            new ToolSelectionEvaluator();

    private final ResponseAccuracyEvaluator responseEvaluator =
            new ResponseAccuracyEvaluator();

    @Test
    void evaluateAgentQuality() throws Exception {

        // 1. Load dataset
        ObjectMapper mapper = new ObjectMapper();

        List<AgentQualityCase> cases;

        try (InputStream input = getClass()
                .getResourceAsStream(
                        "/evaluation/agent-quality-dataset.json")) {

            if (input == null) {
                throw new IllegalStateException(
                        "Quality dataset not found"
                );
            }

            cases = mapper.readValue(
                    input,
                    new TypeReference<List<AgentQualityCase>>() {}
            );
        }

        assertFalse(cases.isEmpty());

        List<AgentQualityResult> results =
                new ArrayList<>();

        // 2. Evaluate each case
        for (AgentQualityCase testCase : cases) {

            clearInvocations(invoiceTool);

            String response = null;
            String error = null;

            try {
                response = billingAgent.chat(testCase.input());
            } catch (Exception e) {
                error = e.getClass().getSimpleName()
                        + ": " + e.getMessage();
            }

            // 3. Collect actual tool calls
            List<ToolCall> actualCalls =
                    mockingDetails(invoiceTool)
                            .getInvocations()
                            .stream()
                            .filter(invocation -> {
                                String name = invocation
                                        .getMethod().getName();

                                return name.equals("getInvoice")
                                        || name.equals("compareInvoices");
                            })
                            .map(invocation -> new ToolCall(
                                    invocation.getMethod().getName(),
                                    Arrays.stream(
                                                    invocation.getArguments()
                                            )
                                            .map(String::valueOf)
                                            .toList()
                            ))
                            .toList();

            // 4. Reuse US-004.1 evaluator
            AgentTestCase toolCase = new AgentTestCase(
                    testCase.id(),
                    "tool_selection",
                    testCase.input(),
                    testCase.expectedTool(),
                    testCase.expectedArguments()
            );

            EvaluationResult toolResult =
                    toolEvaluator.evaluate(toolCase, actualCalls);

            // 5. Evaluate response accuracy
            EvaluationResult responseResult =
                    responseEvaluator.evaluate(
                            testCase, response
                    );

            AgentQualityResult result =
                    new AgentQualityResult(
                            testCase.id(),
                            toolResult,
                            responseResult,
                            response,
                            error
                    );

            results.add(result);

            System.out.printf(
                    "%s | Tool: %s | Response: %s | Overall: %s%n",
                    result.testId(),
                    toolResult.passed(),
                    responseResult.passed(),
                    result.passed()
            );
        }

        // 6. Generate report
        Path reportPath = Path.of(
                "target",
                "agent-evaluation",
                "quality-report.csv"
        );

        AgentQualityReport.writeCsv(
                reportPath, results
        );

        System.out.println(
                AgentQualityReport.summarize(results)
        );

        System.out.println(
                "Report: " + reportPath.toAbsolutePath()
        );

        // 7. Mark Maven build as failed if any case failed
        assertTrue(
                results.stream().allMatch(AgentQualityResult::passed),
                "Agent quality evaluation failed. "
                        + "Check the CSV report."
        );
    }
}