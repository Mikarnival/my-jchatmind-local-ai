package com.mika.jchatmind.evaluation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ResponseAccuracyEvaluatorTest {

    private final ResponseAccuracyEvaluator evaluator =
            new ResponseAccuracyEvaluator();

    private AgentQualityCase testCase() {
        return new AgentQualityCase(
                "QUALITY-002",
                "What is the amount and status of INV-1002?",
                List.of(new ToolCall("getInvoice", List.of("INV-1002"))),
                List.of("249.00", "Unpaid"),
                true
        );
    }

    @Test
    void shouldPassForCorrectResponse() {

        String response =
                "The amount is 249.00 and the status is Unpaid.";

        EvaluationResult result =
                evaluator.evaluate(testCase(), response);

        assertTrue(result.passed());
    }

    @Test
    void shouldFailForIncorrectAmount() {

        String response =
                "The amount is 250.00 and the status is Unpaid.";

        EvaluationResult result =
                evaluator.evaluate(testCase(), response);

        assertFalse(result.passed());
    }

    @Test
    void shouldFailForUnsupportedCurrency() {

        String response =
                "The amount is $249.00 and the status is Unpaid.";

        EvaluationResult result =
                evaluator.evaluate(testCase(), response);

        assertFalse(result.passed());
        assertTrue(result.reason().contains(
                "Currency check passed: false"
        ));
    }

    @Test
    void shouldFailForEmptyResponse() {

        EvaluationResult result =
                evaluator.evaluate(testCase(), "");

        assertFalse(result.passed());
        assertEquals(0.0, result.score());
    }
}