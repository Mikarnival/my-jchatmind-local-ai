package com.mika.jchatmind.evaluation;

import java.util.List;

public record ToolCall(
        String toolName,
        List<String> arguments
) {}
