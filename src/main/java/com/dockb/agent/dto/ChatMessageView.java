package com.dockb.agent.dto;

import java.time.Instant;
import java.util.List;

public record ChatMessageView(
        String id,
        String role,
        String content,
        boolean demoMode,
        List<Citation> citations,
        List<ToolTraceView> toolTraces,
        Instant createdAt
) {
}
