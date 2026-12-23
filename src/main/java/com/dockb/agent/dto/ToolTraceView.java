package com.dockb.agent.dto;

public record ToolTraceView(
        int stepIndex,
        String toolName,
        String argumentsJson,
        String resultJson,
        boolean success,
        String errorMessage,
        long durationMs
) {
}
