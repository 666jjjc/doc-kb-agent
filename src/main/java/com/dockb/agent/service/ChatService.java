package com.dockb.agent.service;

import com.dockb.agent.agent.AgentOrchestrator;
import com.dockb.agent.agent.AgentTurn;
import com.dockb.agent.config.AppProperties;
import com.dockb.agent.domain.ChatMessage;
import com.dockb.agent.domain.ChatSession;
import com.dockb.agent.domain.ToolTrace;
import com.dockb.agent.dto.ChatMessageView;
import com.dockb.agent.dto.ChatTurnResponse;
import com.dockb.agent.dto.Citation;
import com.dockb.agent.dto.SessionView;
import com.dockb.agent.dto.SystemStatus;
import com.dockb.agent.dto.ToolTraceView;
import com.dockb.agent.repo.ChatMessageRepository;
import com.dockb.agent.repo.ChatSessionRepository;
import com.dockb.agent.repo.ToolTraceRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class ChatService {

    private final ChatSessionRepository sessionRepository;
    private final ChatMessageRepository messageRepository;
    private final ToolTraceRepository traceRepository;
    private final AgentOrchestrator orchestrator;
    private final DocumentService documentService;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;

    public ChatService(
            ChatSessionRepository sessionRepository,
            ChatMessageRepository messageRepository,
            ToolTraceRepository traceRepository,
            AgentOrchestrator orchestrator,
            DocumentService documentService,
            AppProperties properties,
            ObjectMapper objectMapper
    ) {
        this.sessionRepository = sessionRepository;
        this.messageRepository = messageRepository;
        this.traceRepository = traceRepository;
        this.orchestrator = orchestrator;
        this.documentService = documentService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public SessionView createSession() {
        ChatSession session = new ChatSession();
        session.setId(UUID.randomUUID().toString());
        Instant now = Instant.now();
        session.setCreatedAt(now);
        session.setUpdatedAt(now);
        sessionRepository.save(session);
        return new SessionView(session.getId(), session.getCreatedAt(), List.of());
    }

    public SessionView getSession(String sessionId) {
        ChatSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("会话不存在"));
        List<ChatMessageView> messages = messageRepository.findBySessionIdOrderByCreatedAtAsc(sessionId).stream()
                .map(this::toView)
                .toList();
        return new SessionView(session.getId(), session.getCreatedAt(), messages);
    }

    @Transactional
    public ChatTurnResponse ask(String sessionId, String content) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("问题不能为空");
        }
        ChatSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("会话不存在"));
        List<ChatMessage> history = messageRepository.findBySessionIdOrderByCreatedAtAsc(sessionId);

        ChatMessage userMessage = new ChatMessage();
        userMessage.setId(UUID.randomUUID().toString());
        userMessage.setSessionId(sessionId);
        userMessage.setRole("user");
        userMessage.setContent(content.trim());
        userMessage.setDemoMode(orchestrator.demoMode());
        userMessage.setCreatedAt(Instant.now());
        messageRepository.save(userMessage);

        AgentTurn turn = orchestrator.answer(content.trim(), history);

        ChatMessage assistant = new ChatMessage();
        assistant.setId(UUID.randomUUID().toString());
        assistant.setSessionId(sessionId);
        assistant.setRole("assistant");
        assistant.setContent(turn.answer());
        assistant.setCitationsJson(writeJson(turn.citations()));
        assistant.setDemoMode(turn.demoMode());
        assistant.setCreatedAt(Instant.now());
        messageRepository.save(assistant);

        for (ToolTraceView view : turn.traces()) {
            ToolTrace trace = new ToolTrace();
            trace.setId(UUID.randomUUID().toString());
            trace.setSessionId(sessionId);
            trace.setMessageId(assistant.getId());
            trace.setStepIndex(view.stepIndex());
            trace.setToolName(view.toolName());
            trace.setArgumentsJson(view.argumentsJson());
            trace.setResultJson(truncate(view.resultJson(), 8000));
            trace.setSuccess(view.success());
            trace.setErrorMessage(view.errorMessage());
            trace.setDurationMs(view.durationMs());
            trace.setCreatedAt(Instant.now());
            traceRepository.save(trace);
        }

        session.setUpdatedAt(Instant.now());
        sessionRepository.save(session);
        return new ChatTurnResponse(
                sessionId,
                assistant.getId(),
                turn.answer(),
                turn.demoMode(),
                turn.citations(),
                turn.traces()
        );
    }

    public SystemStatus status() {
        return new SystemStatus(
                orchestrator.demoMode(),
                properties.getLlm().getModel(),
                properties.getLlm().getBaseUrl(),
                documentService.count()
        );
    }

    private ChatMessageView toView(ChatMessage message) {
        List<Citation> citations = readCitations(message.getCitationsJson());
        List<ToolTraceView> traces = new ArrayList<>();
        if ("assistant".equals(message.getRole())) {
            traces = traceRepository.findByMessageIdOrderByStepIndexAsc(message.getId()).stream()
                    .map(trace -> new ToolTraceView(
                            trace.getStepIndex(),
                            trace.getToolName(),
                            trace.getArgumentsJson(),
                            trace.getResultJson(),
                            trace.isSuccess(),
                            trace.getErrorMessage(),
                            trace.getDurationMs()
                    ))
                    .toList();
        }
        return new ChatMessageView(
                message.getId(),
                message.getRole(),
                message.getContent(),
                message.isDemoMode(),
                citations,
                traces,
                message.getCreatedAt()
        );
    }

    private List<Citation> readCitations(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return "[]";
        }
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
