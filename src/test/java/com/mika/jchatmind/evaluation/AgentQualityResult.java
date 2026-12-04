package com.mika.jchatmind.evaluation;

public record AgentQualityResult(
        String testId,
        EvaluationResult toolResult,
        EvaluationResult responseResult,
        String response,
        String error
) {
    public boolean passed() {
        return toolResult.passed()
                && responseResult.passed()
                && error == null;
    }
}