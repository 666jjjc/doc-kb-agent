package com.dockb.agent.tool;

import com.dockb.agent.config.AppProperties;
import com.dockb.agent.domain.DocumentChunk;
import com.dockb.agent.domain.DocumentEntity;
import com.dockb.agent.dto.DocumentView;
import com.dockb.agent.dto.SearchHit;
import com.dockb.agent.retrieval.Bm25Retriever;
import com.dockb.agent.service.DocumentService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class KnowledgeTools {

    public static final String SEARCH = "search_knowledge_base";
    public static final String LIST = "list_documents";
    public static final String READ = "read_document_section";
    public static final String SUMMARIZE = "summarize_document";
    public static final String COMPARE = "compare_documents";

    private final DocumentService documentService;
    private final Bm25Retriever retriever;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;

    public KnowledgeTools(
            DocumentService documentService,
            Bm25Retriever retriever,
            AppProperties properties,
            ObjectMapper objectMapper
    ) {
        this.documentService = documentService;
        this.retriever = retriever;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public ToolResult execute(String toolName, String argumentsJson) {
        try {
            JsonNode args = parseArgs(argumentsJson);
            return switch (toolName) {
                case SEARCH -> search(args);
                case LIST -> listDocuments();
                case READ -> readSection(args);
                case SUMMARIZE -> summarize(args);
                case COMPARE -> compare(args);
                default -> ToolResult.fail("未知工具：" + toolName);
            };
        } catch (IllegalArgumentException ex) {
            return ToolResult.fail(ex.getMessage());
        } catch (Exception ex) {
            return ToolResult.fail("工具执行失败：" + ex.getMessage());
        }
    }

    public List<SearchHit> parseSearchHits(String resultJson) {
        try {
            JsonNode root = objectMapper.readTree(resultJson);
            JsonNode hits = root.path("hits");
            List<SearchHit> parsed = new ArrayList<>();
            if (hits.isArray()) {
                for (JsonNode hit : hits) {
                    parsed.add(new SearchHit(
                            hit.path("documentId").asText(),
                            hit.path("documentName").asText(),
                            hit.path("chunkIndex").asInt(),
                            hit.path("pageNumber").isNull() || hit.path("pageNumber").isMissingNode()
                                    ? null : hit.path("pageNumber").asInt(),
                            hit.path("location").asText(),
                            hit.path("snippet").asText(),
                            hit.path("content").asText(),
                            hit.path("score").asDouble()
                    ));
                }
            }
            return parsed;
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private ToolResult search(JsonNode args) throws JsonProcessingException {
        String query = requiredText(args, "query");
        int topK = args.path("topK").asInt(properties.getRetrievalTopK());
        topK = Math.max(1, Math.min(topK, 8));
        List<SearchHit> hits = retriever.searchRelevant(query, topK);
        ObjectNode root = objectMapper.createObjectNode();
        root.put("query", query);
        root.put("hitCount", hits.size());
        ArrayNode array = root.putArray("hits");
        for (SearchHit hit : hits) {
            array.add(hitNode(hit));
        }
        if (hits.isEmpty()) {
            root.put("message", "知识库中没有检索到相关内容");
        }
        return ToolResult.ok(objectMapper.writeValueAsString(root));
    }

    private ToolResult listDocuments() throws JsonProcessingException {
        List<DocumentView> documents = documentService.listDocuments();
        ObjectNode root = objectMapper.createObjectNode();
        root.put("count", documents.size());
        ArrayNode array = root.putArray("documents");
        for (DocumentView document : documents) {
            ObjectNode node = array.addObject();
            node.put("id", document.id());
            node.put("filename", document.filename());
            node.put("chunkCount", document.chunkCount());
            node.put("fileSize", document.fileSize());
        }
        return ToolResult.ok(objectMapper.writeValueAsString(root));
    }

    private ToolResult readSection(JsonNode args) throws JsonProcessingException {
        DocumentEntity document = resolveDocument(args);
        List<DocumentChunk> chunks = documentService.chunksOf(document.getId());
        if (chunks.isEmpty()) {
            return ToolResult.fail("该文档没有可读取的文本块");
        }
        DocumentChunk selected = null;
        if (args.hasNonNull("chunkIndex")) {
            int chunkIndex = args.path("chunkIndex").asInt();
            selected = chunks.stream()
                    .filter(chunk -> chunk.getChunkIndex() == chunkIndex)
                    .findFirst()
                    .orElse(null);
        } else if (args.hasNonNull("pageNumber")) {
            int pageNumber = args.path("pageNumber").asInt();
            selected = chunks.stream()
                    .filter(chunk -> pageNumber == (chunk.getPageNumber() == null ? -1 : chunk.getPageNumber()))
                    .findFirst()
                    .orElse(null);
        } else {
            selected = chunks.get(0);
        }
        if (selected == null) {
            return ToolResult.fail("指定的页码或文本块不存在");
        }
        ObjectNode root = objectMapper.createObjectNode();
        root.put("documentId", document.getId());
        root.put("documentName", document.getOriginalFilename());
        root.put("chunkIndex", selected.getChunkIndex());
        if (selected.getPageNumber() == null) {
            root.putNull("pageNumber");
        } else {
            root.put("pageNumber", selected.getPageNumber());
        }
        root.put("location", selected.getLocationLabel());
        root.put("content", selected.getContent());
        root.put("snippet", retriever.snippet(selected.getContent(), selected.getContent()));
        return ToolResult.ok(objectMapper.writeValueAsString(root));
    }

    private ToolResult summarize(JsonNode args) throws JsonProcessingException {
        DocumentEntity document = resolveDocument(args);
        List<DocumentChunk> chunks = documentService.chunksOf(document.getId());
        List<String> points = extractKeyLines(document.getParsedText(), 10);
        ObjectNode root = objectMapper.createObjectNode();
        root.put("documentId", document.getId());
        root.put("documentName", document.getOriginalFilename());
        root.put("chunkCount", chunks.size());
        ArrayNode array = root.putArray("keyPoints");
        points.forEach(array::add);
        if (!chunks.isEmpty()) {
            DocumentChunk first = chunks.get(0);
            root.put("location", first.getLocationLabel());
            root.put("chunkIndex", first.getChunkIndex());
            if (first.getPageNumber() == null) {
                root.putNull("pageNumber");
            } else {
                root.put("pageNumber", first.getPageNumber());
            }
            root.put("snippet", retriever.snippet(first.getContent(), first.getContent()));
        }
        root.put("summary", String.join("；", points));
        return ToolResult.ok(objectMapper.writeValueAsString(root));
    }

    private ToolResult compare(JsonNode args) throws JsonProcessingException {
        DocumentEntity left = resolveNamed(args, "left", "documentA", "leftDocument");
        DocumentEntity right = resolveNamed(args, "right", "documentB", "rightDocument");
        if (left.getId().equals(right.getId())) {
            return ToolResult.fail("请选择两份不同的文档进行比较");
        }
        String topic = args.path("topic").asText("");
        List<String> leftPoints = extractKeyLines(left.getParsedText(), 8);
        List<String> rightPoints = extractKeyLines(right.getParsedText(), 8);
        ObjectNode root = objectMapper.createObjectNode();
        root.put("topic", topic);
        root.set("left", documentPoints(left, leftPoints));
        root.set("right", documentPoints(right, rightPoints));
        ArrayNode shared = root.putArray("shared");
        ArrayNode onlyLeft = root.putArray("onlyLeft");
        ArrayNode onlyRight = root.putArray("onlyRight");
        Set<String> rightSet = new LinkedHashSet<>(rightPoints);
        Set<String> leftSet = new LinkedHashSet<>(leftPoints);
        for (String point : leftPoints) {
            if (rightSet.contains(point)) {
                shared.add(point);
            } else {
                onlyLeft.add(point);
            }
        }
        for (String point : rightPoints) {
            if (!leftSet.contains(point)) {
                onlyRight.add(point);
            }
        }
        if (!topic.isBlank()) {
            List<SearchHit> leftHits = retriever.searchRelevant(topic + " " + left.getOriginalFilename(), 2)
                    .stream()
                    .filter(hit -> hit.documentId().equals(left.getId()))
                    .toList();
            List<SearchHit> rightHits = retriever.searchRelevant(topic + " " + right.getOriginalFilename(), 2)
                    .stream()
                    .filter(hit -> hit.documentId().equals(right.getId()))
                    .toList();
            root.set("leftTopicHits", hitsArray(leftHits.isEmpty()
                    ? retriever.search(topic, 5).stream().filter(hit -> hit.documentId().equals(left.getId())).limit(2).toList()
                    : leftHits));
            root.set("rightTopicHits", hitsArray(rightHits.isEmpty()
                    ? retriever.search(topic, 5).stream().filter(hit -> hit.documentId().equals(right.getId())).limit(2).toList()
                    : rightHits));
        }
        return ToolResult.ok(objectMapper.writeValueAsString(root));
    }

    private ObjectNode documentPoints(DocumentEntity document, List<String> points) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("documentId", document.getId());
        node.put("documentName", document.getOriginalFilename());
        ArrayNode array = node.putArray("keyPoints");
        points.forEach(array::add);
        List<DocumentChunk> chunks = documentService.chunksOf(document.getId());
        if (!chunks.isEmpty()) {
            node.put("location", chunks.get(0).getLocationLabel());
            node.put("chunkIndex", chunks.get(0).getChunkIndex());
            if (chunks.get(0).getPageNumber() == null) {
                node.putNull("pageNumber");
            } else {
                node.put("pageNumber", chunks.get(0).getPageNumber());
            }
            node.put("snippet", retriever.snippet(chunks.get(0).getContent(), chunks.get(0).getContent()));
        }
        return node;
    }

    private ArrayNode hitsArray(List<SearchHit> hits) {
        ArrayNode array = objectMapper.createArrayNode();
        for (SearchHit hit : hits) {
            array.add(hitNode(hit));
        }
        return array;
    }

    private ObjectNode hitNode(SearchHit hit) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("documentId", hit.documentId());
        node.put("documentName", hit.documentName());
        node.put("chunkIndex", hit.chunkIndex());
        if (hit.pageNumber() == null) {
            node.putNull("pageNumber");
        } else {
            node.put("pageNumber", hit.pageNumber());
        }
        node.put("location", hit.location());
        node.put("snippet", hit.snippet());
        node.put("content", hit.content());
        node.put("score", hit.score());
        return node;
    }

    private DocumentEntity resolveDocument(JsonNode args) {
        if (args.hasNonNull("documentId")) {
            return documentService.requireDocument(args.path("documentId").asText());
        }
        if (args.hasNonNull("documentName")) {
            return documentService.findByNameOrId(args.path("documentName").asText());
        }
        if (args.hasNonNull("filename")) {
            return documentService.findByNameOrId(args.path("filename").asText());
        }
        throw new IllegalArgumentException("请提供 documentId 或 documentName");
    }

    private DocumentEntity resolveNamed(JsonNode args, String... keys) {
        for (String key : keys) {
            if (args.hasNonNull(key) && !args.path(key).asText().isBlank()) {
                return documentService.findByNameOrId(args.path(key).asText());
            }
        }
        throw new IllegalArgumentException("比较文档时需要提供两份文档的名称或编号");
    }

    private List<String> extractKeyLines(String text, int limit) {
        List<String> points = new ArrayList<>();
        if (text == null) {
            return points;
        }
        for (String raw : text.split("\\R")) {
            String line = raw.replaceFirst("^#+\\s*", "").trim();
            if (line.length() < 4) {
                continue;
            }
            if (line.contains("：") || line.contains(":") || line.matches(".*\\d+.*")) {
                points.add(line.length() > 80 ? line.substring(0, 80) + "…" : line);
            }
            if (points.size() >= limit) {
                break;
            }
        }
        if (points.isEmpty()) {
            String compact = text.replaceAll("\\s+", " ").trim();
            if (!compact.isEmpty()) {
                points.add(compact.length() > 120 ? compact.substring(0, 120) + "…" : compact);
            }
        }
        return points;
    }

    private JsonNode parseArgs(String argumentsJson) throws JsonProcessingException {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return objectMapper.createObjectNode();
        }
        return objectMapper.readTree(argumentsJson);
    }

    private String requiredText(JsonNode args, String field) {
        String value = args.path(field).asText("");
        if (value.isBlank()) {
            throw new IllegalArgumentException("缺少参数：" + field);
        }
        return value;
    }

    public String toolDefinitionsJson() {
        return """
                [
                  {
                    "type": "function",
                    "function": {
                      "name": "search_knowledge_base",
                      "description": "在已上传文档中检索相关片段，返回文档名、页码或块序号以及原文摘录。",
                      "parameters": {
                        "type": "object",
                        "properties": {
                          "query": {"type": "string", "description": "检索问题或关键词"},
                          "topK": {"type": "integer", "description": "返回条数，默认 5"}
                        },
                        "required": ["query"]
                      }
                    }
                  },
                  {
                    "type": "function",
                    "function": {
                      "name": "list_documents",
                      "description": "列出知识库中已上传的文档。",
                      "parameters": {"type": "object", "properties": {}}
                    }
                  },
                  {
                    "type": "function",
                    "function": {
                      "name": "read_document_section",
                      "description": "按文档编号或文件名读取指定页或文本块。",
                      "parameters": {
                        "type": "object",
                        "properties": {
                          "documentId": {"type": "string"},
                          "documentName": {"type": "string"},
                          "chunkIndex": {"type": "integer", "description": "从 0 开始的块序号"},
                          "pageNumber": {"type": "integer", "description": "PDF 页码，从 1 开始"}
                        }
                      }
                    }
                  },
                  {
                    "type": "function",
                    "function": {
                      "name": "summarize_document",
                      "description": "总结一份已上传文档的要点。",
                      "parameters": {
                        "type": "object",
                        "properties": {
                          "documentId": {"type": "string"},
                          "documentName": {"type": "string"}
                        }
                      }
                    }
                  },
                  {
                    "type": "function",
                    "function": {
                      "name": "compare_documents",
                      "description": "比较两份已上传文档的要点，可指定比较主题。",
                      "parameters": {
                        "type": "object",
                        "properties": {
                          "left": {"type": "string", "description": "第一份文档的名称或编号"},
                          "right": {"type": "string", "description": "第二份文档的名称或编号"},
                          "topic": {"type": "string"}
                        },
                        "required": ["left", "right"]
                      }
                    }
                  }
                ]
                """;
    }

    public boolean isKnownTool(String name) {
        if (name == null) {
            return false;
        }
        return switch (name.toLowerCase(Locale.ROOT)) {
            case SEARCH, LIST, READ, SUMMARIZE, COMPARE -> true;
            default -> false;
        };
    }
}
