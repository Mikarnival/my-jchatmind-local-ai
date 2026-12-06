package com.mika.jchatmind.evaluation;

import java.util.List;

public class ToolSelectionEvaluator {

    public EvaluationResult evaluate(
            String testId,
            List<ToolCall> expectedCalls,
            List<ToolCall> actualCalls
    ) {
        boolean passed = expectedCalls.equals(actualCalls);

        return new EvaluationResult(
                testId,
                passed,
                passed ? 1.0 : 0.0,
                "tool_selection",
                "Expected: " + expectedCalls
                        + "; Actual: " + actualCalls
        );
    }
}
