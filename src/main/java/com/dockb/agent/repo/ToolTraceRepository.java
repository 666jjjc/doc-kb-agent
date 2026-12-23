package com.dockb.agent.repo;

import com.dockb.agent.domain.ToolTrace;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ToolTraceRepository extends JpaRepository<ToolTrace, String> {

    List<ToolTrace> findByMessageIdOrderByStepIndexAsc(String messageId);

    List<ToolTrace> findBySessionIdOrderByCreatedAtAsc(String sessionId);
}
