package com.dockb.agent.dto;

public record Citation(
        String documentId,
        String documentName,
        Integer pageNumber,
        Integer chunkIndex,
        String location,
        String snippet
) {
}
