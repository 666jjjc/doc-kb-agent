package com.dockb.agent.repo;

import com.dockb.agent.domain.DocumentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DocumentRepository extends JpaRepository<DocumentEntity, String> {

    List<DocumentEntity> findAllByOrderByCreatedAtDesc();

    Optional<DocumentEntity> findByOriginalFilename(String originalFilename);
}
