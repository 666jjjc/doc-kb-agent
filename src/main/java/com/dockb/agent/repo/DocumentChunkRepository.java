package com.dockb.agent.repo;

import com.dockb.agent.domain.DocumentChunk;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DocumentChunkRepository extends JpaRepository<DocumentChunk, String> {

    List<DocumentChunk> findByDocumentIdOrderByChunkIndexAsc(String documentId);

    Optional<DocumentChunk> findByDocumentIdAndChunkIndex(String documentId, int chunkIndex);

    List<DocumentChunk> findByDocumentIdAndPageNumberOrderByChunkIndexAsc(String documentId, int pageNumber);

    void deleteByDocumentId(String documentId);
}
