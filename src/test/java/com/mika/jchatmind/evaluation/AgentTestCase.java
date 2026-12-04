package com.mika.jchatmind.evaluation;

import java.util.List;

public record AgentTestCase(
        String id,
        String category,
        String input,
        String expectedTool,
        List<String> expectedArguments
) {}