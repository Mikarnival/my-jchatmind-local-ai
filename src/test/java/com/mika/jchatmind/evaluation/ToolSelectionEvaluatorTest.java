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
                List.of(new ToolCall("getInvoice", List.of("INV-1002")))
        );

        List<ToolCall> actualCalls = List.of(
                new ToolCall(
                        "getInvoice",
                        List.of("INV-1002")
                )
        );

        EvaluationResult result =
                evaluator.evaluate(
                        testCase.id(), testCase.expectedToolCalls(), actualCalls
                );

        assertTrue(result.passed());
        assertEquals(1.0, result.score());
    }

    @Test
    void shouldFailForUnexpectedToolCall() {

        AgentTestCase testCase = new AgentTestCase(
                "AGENT-001",
                "tool_selection",
                "What is an invoice?",
                List.of()
        );

        List<ToolCall> actualCalls = List.of(
                new ToolCall(
                        "getInvoice",
                        List.of("INV-1234")
                )
        );

        EvaluationResult result =
                evaluator.evaluate(
                        testCase.id(), testCase.expectedToolCalls(), actualCalls
                );

        assertFalse(result.passed());
        assertEquals(0.0, result.score());
    }

    @Test
    void shouldFailForWrongArgumentOrder() {

        AgentTestCase testCase = new AgentTestCase(
                "AGENT-004",
                "tool_selection",
                "Compare INV-1002 and INV-1001",
                List.of(new ToolCall(
                        "compareInvoices", List.of("INV-1002", "INV-1001")
                ))
        );

        List<ToolCall> actualCalls = List.of(
                new ToolCall(
                        "compareInvoices",
                        List.of("INV-1001", "INV-1002")
                )
        );

        EvaluationResult result =
                evaluator.evaluate(
                        testCase.id(), testCase.expectedToolCalls(), actualCalls
                );

        assertFalse(result.passed());
    }
    @Test
    void shouldPassWhenNoToolCallsAreExpectedOrActual() {
        assertTrue(evaluator.evaluate("NONE", List.of(), List.of()).passed());
    }

    @Test
    void shouldStrictlyCompareMultipleExpectedToolCalls() {
        ToolCall first = new ToolCall("getInvoice", List.of("INV-1001"));
        ToolCall second = new ToolCall("getInvoice", List.of("INV-1002"));
        List<ToolCall> expectedCalls = List.of(first, second);
        List<ToolCall> actualCalls = List.of(
                new ToolCall("getInvoice", List.of("INV-1001")),
                new ToolCall("getInvoice", List.of("INV-1002"))
        );

        EvaluationResult result = evaluator.evaluate(
                "MULTI-001", expectedCalls, actualCalls
        );

        assertAll(
                () -> assertTrue(result.passed()),
                () -> assertEquals(1.0, result.score()),
                () -> assertEquals("MULTI-001", result.testId()),
                () -> assertFalse(evaluator.evaluate(
                        "ORDER", expectedCalls, List.of(second, first)
                ).passed()),
                () -> assertFalse(evaluator.evaluate(
                        "MISSING", expectedCalls, List.of(first)
                ).passed()),
                () -> assertFalse(evaluator.evaluate(
                        "EXTRA", expectedCalls, List.of(first, second, second)
                ).passed()),
                () -> assertFalse(evaluator.evaluate(
                        "NAME", expectedCalls, List.of(
                                first, new ToolCall("otherTool", second.arguments())
                        )
                ).passed())
        );
    }
}