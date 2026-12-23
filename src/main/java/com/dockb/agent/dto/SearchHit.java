package com.dockb.agent.dto;

public record SearchHit(
        String documentId,
        String documentName,
        int chunkIndex,
        Integer pageNumber,
        String location,
        String snippet,
        String content,
        double score
) {
}
