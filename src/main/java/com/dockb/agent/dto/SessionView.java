package com.dockb.agent.dto;

import java.time.Instant;
import java.util.List;

public record SessionView(
        String id,
        Instant createdAt,
        List<ChatMessageView> messages
) {
}
