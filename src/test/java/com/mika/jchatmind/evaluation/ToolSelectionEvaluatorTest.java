package com.mika.jchatmind.evaluation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ToolSelectionEvaluatorTest {

    private final ToolSelectionEvaluator evaluator =
            new ToolSelectionEvaluator();

    @Test
    void shouldPassWhenCorrectToolIsCalled() {

        AgentTestCase testCase = new AgentTestCase(
                "AGENT-002",
                "tool_selection",
                "Look up INV-1002",
                "getInvoice",
                List.of("INV-1002")
        );

        List<ToolCall> actualCalls = List.of(
                new ToolCall(
                        "getInvoice",
                        List.of("INV-1002")
                )
        );

        EvaluationResult result =
                evaluator.evaluate(testCase, actualCalls);

        assertTrue(result.passed());
        assertEquals(1.0, result.score());
    }

    @Test
    void shouldFailForUnexpectedToolCall() {

        AgentTestCase testCase = new AgentTestCase(
                "AGENT-001",
                "tool_selection",
                "What is an invoice?",
                "NONE",
                List.of()
        );

        List<ToolCall> actualCalls = List.of(
                new ToolCall(
                        "getInvoice",
                        List.of("INV-1234")
                )
        );

        EvaluationResult result =
                evaluator.evaluate(testCase, actualCalls);

        assertFalse(result.passed());
        assertEquals(0.0, result.score());
    }

    @Test
    void shouldFailForWrongArgumentOrder() {

        AgentTestCase testCase = new AgentTestCase(
                "AGENT-004",
                "tool_selection",
                "Compare INV-1002 and INV-1001",
                "compareInvoices",
                List.of("INV-1002", "INV-1001")
        );

        List<ToolCall> actualCalls = List.of(
                new ToolCall(
                        "compareInvoices",
                        List.of("INV-1001", "INV-1002")
                )
        );

        EvaluationResult result =
                evaluator.evaluate(testCase, actualCalls);

        assertFalse(result.passed());
    }
}