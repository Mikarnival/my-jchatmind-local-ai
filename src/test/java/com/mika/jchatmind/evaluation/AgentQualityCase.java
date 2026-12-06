package com.mika.jchatmind.evaluation;

import java.util.List;

public record AgentQualityCase(
        String id,
        String input,
        List<ToolCall> expectedToolCalls,
        List<String> expectedFacts,
        boolean forbidCurrency
) {}