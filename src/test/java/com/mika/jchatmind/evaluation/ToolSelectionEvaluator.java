package com.mika.jchatmind.evaluation;

import java.util.List;

public class ToolSelectionEvaluator {

    public EvaluationResult evaluate(
            AgentTestCase testCase,
            List<ToolCall> actualCalls
    ) {

        // 1. Build expected tool calls
        List<ToolCall> expectedCalls;

        if ("NONE".equals(testCase.expectedTool())) {
            expectedCalls = List.of();
        } else {
            expectedCalls = List.of(
                    new ToolCall(
                            testCase.expectedTool(),
                            testCase.expectedArguments()
                    )
            );
        }

        // 2. Compare expected and actual
        boolean passed = expectedCalls.equals(actualCalls);

        // 3. Build evaluation result
        return new EvaluationResult(
                testCase.id(),
                passed,
                passed ? 1.0 : 0.0,
                "tool_selection",
                "Expected: " + expectedCalls
                        + "; Actual: " + actualCalls
        );
    }
}
