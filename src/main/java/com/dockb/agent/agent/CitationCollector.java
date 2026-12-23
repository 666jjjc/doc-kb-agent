package com.dockb.agent.agent;

import com.dockb.agent.dto.Citation;
import com.dockb.agent.dto.SearchHit;
import com.dockb.agent.dto.ToolTraceView;
import com.dockb.agent.tool.KnowledgeTools;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class CitationCollector {

    private final KnowledgeTools tools;
    private final ObjectMapper objectMapper;

    public CitationCollector(KnowledgeTools tools, ObjectMapper objectMapper) {
        this.tools = tools;
        this.objectMapper = objectMapper;
    }

    public List<Citation> fromTraces(List<ToolTraceView> traces) {
        Map<String, Citation> unique = new LinkedHashMap<>();
        for (ToolTraceView trace : traces) {
            if (!trace.success() || trace.resultJson() == null || trace.resultJson().isBlank()) {
                continue;
            }
            switch (trace.toolName()) {
                case KnowledgeTools.SEARCH -> {
                    for (SearchHit hit : tools.parseSearchHits(trace.resultJson())) {
                        put(unique, citationFromHit(hit));
                    }
                }
                case KnowledgeTools.READ -> readCitation(trace.resultJson()).ifPresent(citation -> put(unique, citation));
                case KnowledgeTools.SUMMARIZE -> summarizeCitation(trace.resultJson()).ifPresent(citation -> put(unique, citation));
                case KnowledgeTools.COMPARE -> compareCitations(trace.resultJson()).forEach(citation -> put(unique, citation));
                case KnowledgeTools.LIST -> {
                    // 列表工具不产生引用
                }
                default -> {
                    // 未知工具忽略
                }
            }
        }
        return new ArrayList<>(unique.values());
    }

    public Citation citationFromHit(SearchHit hit) {
        return new Citation(
                hit.documentId(),
                hit.documentName(),
                hit.pageNumber(),
                hit.chunkIndex(),
                hit.location(),
                hit.snippet()
        );
    }

    private void put(Map<String, Citation> unique, Citation citation) {
        String key = citation.documentName() + ":" + citation.location() + ":" + citation.snippet();
        unique.putIfAbsent(key, citation);
    }

    private java.util.Optional<Citation> readCitation(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            return java.util.Optional.of(new Citation(
                    node.path("documentId").asText(),
                    node.path("documentName").asText(),
                    node.path("pageNumber").isNull() || node.path("pageNumber").isMissingNode()
                            ? null : node.path("pageNumber").asInt(),
                    node.path("chunkIndex").asInt(),
                    node.path("location").asText(),
                    node.path("snippet").asText(node.path("content").asText())
            ));
        } catch (Exception ex) {
            return java.util.Optional.empty();
        }
    }

    private java.util.Optional<Citation> summarizeCitation(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            return java.util.Optional.of(new Citation(
                    node.path("documentId").asText(),
                    node.path("documentName").asText(),
                    node.path("pageNumber").isNull() || node.path("pageNumber").isMissingNode()
                            ? null : node.path("pageNumber").asInt(),
                    node.path("chunkIndex").isMissingNode() ? 0 : node.path("chunkIndex").asInt(),
                    node.path("location").asText("第 1 块"),
                    node.path("snippet").asText(node.path("summary").asText())
            ));
        } catch (Exception ex) {
            return java.util.Optional.empty();
        }
    }

    private List<Citation> compareCitations(String json) {
        List<Citation> citations = new ArrayList<>();
        try {
            JsonNode node = objectMapper.readTree(json);
            citationFromDocNode(node.path("left")).ifPresent(citations::add);
            citationFromDocNode(node.path("right")).ifPresent(citations::add);
        } catch (Exception ignored) {
            return List.of();
        }
        return citations;
    }

    private java.util.Optional<Citation> citationFromDocNode(JsonNode node) {
        if (node == null || node.isMissingNode() || node.path("documentId").asText("").isBlank()) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(new Citation(
                node.path("documentId").asText(),
                node.path("documentName").asText(),
                node.path("pageNumber").isNull() || node.path("pageNumber").isMissingNode()
                        ? null : node.path("pageNumber").asInt(),
                node.path("chunkIndex").isMissingNode() ? 0 : node.path("chunkIndex").asInt(),
                node.path("location").asText("第 1 块"),
                node.path("snippet").asText("")
        ));
    }
}
