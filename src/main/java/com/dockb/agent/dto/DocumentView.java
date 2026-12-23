package com.dockb.agent.dto;

import java.time.Instant;

public record DocumentView(
        String id,
        String filename,
        String contentType,
        long fileSize,
        int chunkCount,
        Instant createdAt
) {
}
