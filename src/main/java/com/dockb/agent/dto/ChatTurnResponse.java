package com.dockb.agent.dto;

import java.util.List;

public record ChatTurnResponse(
        String sessionId,
        String messageId,
        String answer,
        boolean demoMode,
        List<Citation> citations,
        List<ToolTraceView> toolTraces
) {
}
