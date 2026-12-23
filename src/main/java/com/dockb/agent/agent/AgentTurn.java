package com.dockb.agent.agent;

import com.dockb.agent.dto.Citation;
import com.dockb.agent.dto.ToolTraceView;

import java.util.List;

public record AgentTurn(
        String answer,
        boolean demoMode,
        List<Citation> citations,
        List<ToolTraceView> traces
) {
}
