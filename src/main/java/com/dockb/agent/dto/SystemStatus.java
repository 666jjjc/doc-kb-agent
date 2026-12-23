package com.dockb.agent.dto;

public record SystemStatus(
        boolean demoMode,
        String model,
        String baseUrl,
        int documentCount
) {
}
