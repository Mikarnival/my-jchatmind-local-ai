package com.mika.jchatmind.evaluation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.billing.BillingAgent;
import com.mika.jchatmind.billing.InvoiceTool;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.InputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(
        named = "RUN_AGENT_EVALUATION",
        matches = "true"
)
class AgentEvaluationTest {

    @Autowired
    private BillingAgent billingAgent;

    @MockitoSpyBean
    private InvoiceTool invoiceTool;

    private final ToolSelectionEvaluator evaluator =
            new ToolSelectionEvaluator();

    @BeforeEach
    void clearToolInvocations() {
        clearInvocations(invoiceTool);
    }

    static Stream<AgentTestCase> loadDataset()
            throws IOException {

        ObjectMapper mapper = new ObjectMapper();

        try (InputStream input =
                     AgentEvaluationTest.class
                             .getResourceAsStream(
                                     "/evaluation/agent-golden-dataset.json"
                             )) {

            if (input == null) {
                throw new IllegalStateException(
                        "Agent golden dataset not found"
                );
            }

            List<AgentTestCase> cases = mapper.readValue(
                    input,
                    new TypeReference<List<AgentTestCase>>() {}
            );

            return cases.stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("loadDataset")
    void evaluateAgent(AgentTestCase testCase) {

        // Arrange
        assertEquals(
                "tool_selection",
                testCase.category()
        );

        // Act: run the real Agent
        String response =
                billingAgent.chat(testCase.input());

        // Collect actual tool invocations
        List<ToolCall> actualCalls =
                mockingDetails(invoiceTool)
                        .getInvocations()
                        .stream()
                        .filter(invocation -> {
                            String name = invocation
                                    .getMethod()
                                    .getName();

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

        // Evaluate
        EvaluationResult result =
                evaluator.evaluate(testCase, actualCalls);

        // Report
        System.out.println("----------------------");
        System.out.println("Test ID: " + testCase.id());
        System.out.println("Input: " + testCase.input());
        System.out.println("Response: " + response);
        System.out.println("Actual calls: " + actualCalls);
        System.out.println("Score: " + result.score());
        System.out.println("Reason: " + result.reason());

        // Assert
        assertNotNull(response);
        assertFalse(response.isBlank());

        assertTrue(
                result.passed(),
                result.reason()
        );
    }
}
