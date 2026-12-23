package com.dockb.agent.agent;

import com.dockb.agent.config.AppProperties;
import com.dockb.agent.domain.ChatMessage;
import com.dockb.agent.dto.Citation;
import com.dockb.agent.dto.SearchHit;
import com.dockb.agent.dto.ToolTraceView;
import com.dockb.agent.llm.LlmClient;
import com.dockb.agent.service.DocumentService;
import com.dockb.agent.tool.KnowledgeTools;
import com.dockb.agent.tool.ToolResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class LiveAgent {

    private static final String SYSTEM_PROMPT = """
            你是文档知识库助手。你必须通过工具获取事实，不能编造知识库中没有的内容。
            可用工具：search_knowledge_base、list_documents、read_document_section、summarize_document、compare_documents。
            回答事实类问题前，先检索知识库；必要时可以连续调用多个工具。
            每个事实性回答都要引用出处：文档名 + 页码或块序号 + 简短原文摘录。
            如果检索结果不足以回答，明确说明知识库中没有找到相关内容。
            使用中文回答。
            """;

    private final AppProperties properties;
    private final LlmClient llmClient;
    private final KnowledgeTools tools;
    private final DocumentService documentService;
    private final CitationCollector citationCollector;
    private final ObjectMapper objectMapper;

    public LiveAgent(
            AppProperties properties,
            LlmClient llmClient,
            KnowledgeTools tools,
            DocumentService documentService,
            CitationCollector citationCollector,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.llmClient = llmClient;
        this.tools = tools;
        this.documentService = documentService;
        this.citationCollector = citationCollector;
        this.objectMapper = objectMapper;
    }

    public AgentTurn answer(String question, List<ChatMessage> history) {
        if (documentService.count() == 0) {
            return new AgentTurn("知识库中还没有文档，请先上传后再提问。", false, List.of(), List.of());
        }

        List<ObjectNode> messages = new ArrayList<>();
        messages.add(message("system", SYSTEM_PROMPT));
        int start = Math.max(0, history.size() - properties.getHistoryLimit());
        for (int i = start; i < history.size(); i++) {
            ChatMessage item = history.get(i);
            if ("user".equals(item.getRole()) || "assistant".equals(item.getRole())) {
                messages.add(message(item.getRole(), item.getContent()));
            }
        }
        messages.add(message("user", question));

        List<ToolTraceView> traces = new ArrayList<>();
        String answer = "";
        boolean usedTools = false;
        try {
            for (int round = 0; round < properties.getMaxToolRounds(); round++) {
                LlmClient.LlmResponse response = llmClient.chat(messages, true, tools.toolDefinitionsJson());
                if (response.hasToolCalls()) {
                    usedTools = true;
                    messages.add(assistantToolCallMessage(response));
                    for (LlmClient.ToolCall call : response.toolCalls()) {
                        ToolTraceView trace = executeAndTrace(traces.size() + 1, call.name(), call.arguments());
                        traces.add(trace);
                        messages.add(toolMessage(call.id(), trace.success() ? trace.resultJson() : trace.errorMessage()));
                    }
                    continue;
                }
                answer = response.content() == null ? "" : response.content().trim();
                break;
            }
        } catch (RuntimeException ex) {
            return fallbackAfterModelError(question, traces, ex.getMessage());
        }

        if (!usedTools) {
            ToolTraceView searchTrace = executeAndTrace(traces.size() + 1, KnowledgeTools.SEARCH, "{\"query\":" + quote(question) + "}");
            traces.add(searchTrace);
            List<SearchHit> hits = searchTrace.success() ? tools.parseSearchHits(searchTrace.resultJson()) : List.of();
            if (hits.isEmpty()) {
                return new AgentTurn(
                        "知识库中没有找到与该问题相关的内容，无法根据已上传文档作答。",
                        false,
                        List.of(),
                        traces
                );
            }
            messages.add(message("system", "下面是检索到的资料，请只根据这些资料回答并给出引用：\n" + searchTrace.resultJson()));
            try {
                LlmClient.LlmResponse grounded = llmClient.chat(messages, false, tools.toolDefinitionsJson());
                answer = grounded.content() == null ? "" : grounded.content().trim();
            } catch (RuntimeException ex) {
                answer = buildGroundedFallback(hits);
            }
        }

        if (answer.isBlank()) {
            answer = "模型没有返回有效回答。";
        }

        List<Citation> citations = citationCollector.fromTraces(traces);
        if (looksLikeFactQuestion(question) && citations.isEmpty() && searchReturnedNothing(traces)) {
            answer = "知识库中没有找到与该问题相关的内容，无法根据已上传文档作答。";
        } else if (!citations.isEmpty() && !answer.contains("来源") && !answer.contains("出处")) {
            answer = answer + "\n\n" + formatCitations(citations);
        }
        return new AgentTurn(answer, false, citations, traces);
    }

    private AgentTurn fallbackAfterModelError(String question, List<ToolTraceView> traces, String error) {
        ToolTraceView searchTrace = executeAndTrace(traces.size() + 1, KnowledgeTools.SEARCH, "{\"query\":" + quote(question) + "}");
        traces.add(searchTrace);
        List<SearchHit> hits = searchTrace.success() ? tools.parseSearchHits(searchTrace.resultJson()) : List.of();
        if (hits.isEmpty()) {
            return new AgentTurn(
                    "模型接口调用失败：" + error + "。同时知识库中没有找到与该问题相关的内容。",
                    false,
                    List.of(),
                    traces
            );
        }
        List<Citation> citations = hits.stream().map(citationCollector::citationFromHit).toList();
        return new AgentTurn(
                "模型接口调用失败，已改为根据检索结果作答。\n" + buildGroundedFallback(hits) + "\n\n" + formatCitations(citations),
                false,
                citations,
                traces
        );
    }

    private String buildGroundedFallback(List<SearchHit> hits) {
        SearchHit top = hits.get(0);
        return "根据知识库中的文档：" + top.content().replaceAll("\\s+", " ").trim();
    }

    private boolean searchReturnedNothing(List<ToolTraceView> traces) {
        boolean sawSearch = false;
        for (ToolTraceView trace : traces) {
            if (KnowledgeTools.SEARCH.equals(trace.toolName())) {
                sawSearch = true;
                if (trace.success() && !tools.parseSearchHits(trace.resultJson()).isEmpty()) {
                    return false;
                }
            }
        }
        return sawSearch;
    }

    private boolean looksLikeFactQuestion(String question) {
        String q = question == null ? "" : question;
        return !(q.contains("有哪些文档") || q.contains("列出文档") || q.contains("文档列表"));
    }

    private String formatCitations(List<Citation> citations) {
        StringBuilder builder = new StringBuilder("来源：");
        int limit = Math.min(3, citations.size());
        for (int i = 0; i < limit; i++) {
            Citation citation = citations.get(i);
            builder.append("\n").append(i + 1).append(". ")
                    .append(citation.documentName()).append(" · ").append(citation.location())
                    .append("：「").append(citation.snippet()).append("」");
        }
        return builder.toString();
    }

    private ToolTraceView executeAndTrace(int step, String toolName, String arguments) {
        long start = System.nanoTime();
        ToolResult result = tools.execute(toolName, arguments);
        long durationMs = Math.max(1, (System.nanoTime() - start) / 1_000_000);
        return new ToolTraceView(
                step,
                toolName,
                arguments,
                result.success() ? result.content() : "",
                result.success(),
                result.errorMessage(),
                durationMs
        );
    }

    private ObjectNode message(String role, String content) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("role", role);
        node.put("content", content);
        return node;
    }

    private ObjectNode assistantToolCallMessage(LlmClient.LlmResponse response) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("role", "assistant");
        if (response.content() == null || response.content().isBlank()) {
            node.putNull("content");
        } else {
            node.put("content", response.content());
        }
        node.set("tool_calls", response.rawMessage().path("tool_calls"));
        return node;
    }

    private ObjectNode toolMessage(String callId, String content) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("role", "tool");
        node.put("tool_call_id", callId);
        node.put("content", content == null ? "" : content);
        return node;
    }

    private String quote(String text) {
        try {
            return objectMapper.writeValueAsString(text);
        } catch (Exception ex) {
            return "\"\"";
        }
    }
}
