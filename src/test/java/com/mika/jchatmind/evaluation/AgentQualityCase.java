package com.mika.jchatmind.evaluation;

import java.util.List;

public record AgentQualityCase(
        String id,
        String input,
        String expectedTool,
        List<String> expectedArguments,
        List<String> expectedFacts,
        boolean forbidCurrency
) {}