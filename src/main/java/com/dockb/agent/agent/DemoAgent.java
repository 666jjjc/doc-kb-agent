package com.dockb.agent.agent;

import com.dockb.agent.domain.ChatMessage;
import com.dockb.agent.dto.Citation;
import com.dockb.agent.dto.DocumentView;
import com.dockb.agent.dto.SearchHit;
import com.dockb.agent.dto.ToolTraceView;
import com.dockb.agent.service.DocumentService;
import com.dockb.agent.tool.KnowledgeTools;
import com.dockb.agent.tool.ToolResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class DemoAgent {

    private final KnowledgeTools tools;
    private final DocumentService documentService;
    private final CitationCollector citationCollector;
    private final ObjectMapper objectMapper;

    public DemoAgent(
            KnowledgeTools tools,
            DocumentService documentService,
            CitationCollector citationCollector,
            ObjectMapper objectMapper
    ) {
        this.tools = tools;
        this.documentService = documentService;
        this.citationCollector = citationCollector;
        this.objectMapper = objectMapper;
    }

    public AgentTurn answer(String question, List<ChatMessage> history) {
        List<ExecutedTool> executed = new ArrayList<>();
        String normalized = question == null ? "" : question.trim();
        if (documentService.count() == 0) {
            return new AgentTurn("知识库中还没有文档，请先上传后再提问。", true, List.of(), List.of());
        }

        Intent intent = classify(normalized);
        switch (intent) {
            case LIST -> runList(executed);
            case SUMMARIZE -> runSummarize(normalized, executed);
            case COMPARE -> runCompare(normalized, executed);
            case READ -> runRead(normalized, executed);
            case SEARCH -> runSearch(normalized, history, executed);
        }

        List<ToolTraceView> traces = toViews(executed);
        List<Citation> citations = citationCollector.fromTraces(traces);
        String answer = buildAnswer(intent, normalized, executed, citations);
        return new AgentTurn(answer, true, citationsForAnswer(intent, citations, executed), traces);
    }

    private void runSearch(String question, List<ChatMessage> history, List<ExecutedTool> executed) {
        String query = enrichQuery(question, history);
        executed.add(call(KnowledgeTools.SEARCH, obj("query", query)));
        List<SearchHit> hits = hitsOf(executed.get(executed.size() - 1));
        if (!hits.isEmpty()) {
            SearchHit top = hits.get(0);
            ObjectNode args = objectMapper.createObjectNode();
            args.put("documentId", top.documentId());
            args.put("chunkIndex", top.chunkIndex());
            executed.add(call(KnowledgeTools.READ, args));
        }
    }

    private void runList(List<ExecutedTool> executed) {
        executed.add(call(KnowledgeTools.LIST, objectMapper.createObjectNode()));
    }

    private void runSummarize(String question, List<ExecutedTool> executed) {
        executed.add(call(KnowledgeTools.LIST, objectMapper.createObjectNode()));
        DocumentView matched = matchDocument(question);
        if (matched == null) {
            List<DocumentView> documents = documentService.listDocuments();
            if (documents.size() == 1) {
                matched = documents.get(0);
            }
        }
        if (matched == null) {
            return;
        }
        ObjectNode args = objectMapper.createObjectNode();
        args.put("documentId", matched.id());
        executed.add(call(KnowledgeTools.SUMMARIZE, args));
    }

    private void runCompare(String question, List<ExecutedTool> executed) {
        executed.add(call(KnowledgeTools.LIST, objectMapper.createObjectNode()));
        List<DocumentView> matched = matchDocuments(question);
        if (matched.size() < 2) {
            List<DocumentView> all = documentService.listDocuments();
            if (all.size() >= 2 && matched.isEmpty()) {
                matched = all.subList(0, 2);
            }
        }
        if (matched.size() < 2) {
            return;
        }
        ObjectNode args = objectMapper.createObjectNode();
        args.put("left", matched.get(0).id());
        args.put("right", matched.get(1).id());
        args.put("topic", question);
        executed.add(call(KnowledgeTools.COMPARE, args));
    }

    private void runRead(String question, List<ExecutedTool> executed) {
        executed.add(call(KnowledgeTools.LIST, objectMapper.createObjectNode()));
        DocumentView matched = matchDocument(question);
        if (matched == null) {
            runSearch(question, List.of(), executed);
            return;
        }
        ObjectNode args = objectMapper.createObjectNode();
        args.put("documentId", matched.id());
        Integer page = extractPage(question);
        if (page != null) {
            args.put("pageNumber", page);
        } else {
            args.put("chunkIndex", 0);
        }
        executed.add(call(KnowledgeTools.READ, args));
    }

    private String buildAnswer(Intent intent, String question, List<ExecutedTool> executed, List<Citation> citations) {
        return switch (intent) {
            case LIST -> formatList(executed);
            case SUMMARIZE -> formatSummarize(executed);
            case COMPARE -> formatCompare(executed);
            case READ -> formatRead(executed, citations, question);
            case SEARCH -> formatSearch(executed, citations, question);
        };
    }

    private List<Citation> citationsForAnswer(
            Intent intent,
            List<Citation> citations,
            List<ExecutedTool> executed
    ) {
        if (intent == Intent.LIST) {
            return List.of();
        }
        if (intent == Intent.SEARCH) {
            ExecutedTool search = executed.stream()
                    .filter(item -> KnowledgeTools.SEARCH.equals(item.toolName))
                    .findFirst()
                    .orElse(null);
            if (search == null || hitsOf(search).isEmpty()) {
                return List.of();
            }
        }
        return citations;
    }

    private String formatSearch(List<ExecutedTool> executed, List<Citation> citations, String question) {
        ExecutedTool search = executed.stream()
                .filter(item -> KnowledgeTools.SEARCH.equals(item.toolName))
                .findFirst()
                .orElse(null);
        if (search == null || !search.result.success()) {
            return "检索知识库时失败，请稍后重试。";
        }
        List<SearchHit> hits = hitsOf(search);
        if (hits.isEmpty()) {
            return "知识库中没有找到与该问题相关的内容，无法根据已上传文档作答。";
        }
        StringBuilder answer = new StringBuilder("根据知识库中的文档：");
        SearchHit top = hits.get(0);
        String topFact = extractFactSentence(top.content(), question);
        answer.append(topFact);
        if (hits.size() > 1 && !hits.get(1).documentId().equals(top.documentId())) {
            String secondFact = extractFactSentence(hits.get(1).content(), question);
            if (!secondFact.equals(topFact)) {
                answer.append(" 另外，").append(secondFact);
            }
        }
        answer.append("\n\n来源：");
        int limit = Math.min(citations.size(), 3);
        for (int i = 0; i < limit; i++) {
            Citation citation = citations.get(i);
            answer.append("\n").append(i + 1).append(". ")
                    .append(citation.documentName()).append(" · ").append(citation.location())
                    .append("：「").append(citation.snippet()).append("」");
        }
        return answer.toString();
    }

    private String formatList(List<ExecutedTool> executed) {
        ExecutedTool list = executed.get(0);
        if (!list.result.success()) {
            return "列出文档失败：" + list.result.errorMessage();
        }
        try {
            JsonNode root = objectMapper.readTree(list.result.content());
            JsonNode documents = root.path("documents");
            if (!documents.isArray() || documents.isEmpty()) {
                return "知识库中还没有文档。";
            }
            StringBuilder answer = new StringBuilder("当前知识库中有 ").append(documents.size()).append(" 份文档：");
            int index = 1;
            for (JsonNode document : documents) {
                answer.append("\n").append(index++).append(". ")
                        .append(document.path("filename").asText())
                        .append("（").append(document.path("chunkCount").asInt()).append(" 块）");
            }
            return answer.toString();
        } catch (Exception ex) {
            return "列出文档失败。";
        }
    }

    private String formatSummarize(List<ExecutedTool> executed) {
        ExecutedTool summarize = executed.stream()
                .filter(item -> KnowledgeTools.SUMMARIZE.equals(item.toolName))
                .findFirst()
                .orElse(null);
        if (summarize == null) {
            return "请说明要总结哪一份文档，例如：总结实习手册。";
        }
        if (!summarize.result.success()) {
            return "总结失败：" + summarize.result.errorMessage();
        }
        try {
            JsonNode root = objectMapper.readTree(summarize.result.content());
            StringBuilder answer = new StringBuilder("《")
                    .append(root.path("documentName").asText())
                    .append("》要点：");
            for (JsonNode point : root.path("keyPoints")) {
                answer.append("\n- ").append(point.asText());
            }
            answer.append("\n\n来源：")
                    .append(root.path("documentName").asText())
                    .append(" · ")
                    .append(root.path("location").asText())
                    .append("：「")
                    .append(root.path("snippet").asText())
                    .append("」");
            return answer.toString();
        } catch (Exception ex) {
            return "总结失败。";
        }
    }

    private String formatCompare(List<ExecutedTool> executed) {
        ExecutedTool compare = executed.stream()
                .filter(item -> KnowledgeTools.COMPARE.equals(item.toolName))
                .findFirst()
                .orElse(null);
        if (compare == null) {
            return "请指定要比较的两份文档，例如：比较实习手册和入职须知。";
        }
        if (!compare.result.success()) {
            return "比较失败：" + compare.result.errorMessage();
        }
        try {
            JsonNode root = objectMapper.readTree(compare.result.content());
            JsonNode left = root.path("left");
            JsonNode right = root.path("right");
            StringBuilder answer = new StringBuilder("比较《")
                    .append(left.path("documentName").asText())
                    .append("》与《")
                    .append(right.path("documentName").asText())
                    .append("》：");
            answer.append("\n\n").append(left.path("documentName").asText()).append("：");
            for (JsonNode point : left.path("keyPoints")) {
                answer.append("\n- ").append(point.asText());
            }
            answer.append("\n\n").append(right.path("documentName").asText()).append("：");
            for (JsonNode point : right.path("keyPoints")) {
                answer.append("\n- ").append(point.asText());
            }
            answer.append("\n\n来源：")
                    .append(left.path("documentName").asText()).append(" · ").append(left.path("location").asText())
                    .append("：「").append(left.path("snippet").asText()).append("」；")
                    .append(right.path("documentName").asText()).append(" · ").append(right.path("location").asText())
                    .append("：「").append(right.path("snippet").asText()).append("」");
            return answer.toString();
        } catch (Exception ex) {
            return "比较失败。";
        }
    }

    private String formatRead(List<ExecutedTool> executed, List<Citation> citations, String question) {
        ExecutedTool read = executed.stream()
                .filter(item -> KnowledgeTools.READ.equals(item.toolName))
                .reduce((first, second) -> second)
                .orElse(null);
        if (read == null || !read.result.success()) {
            return formatSearch(executed, citations, question);
        }
        try {
            JsonNode root = objectMapper.readTree(read.result.content());
            return "《" + root.path("documentName").asText() + "》" + root.path("location").asText() + "：\n"
                    + root.path("content").asText()
                    + "\n\n来源：" + root.path("documentName").asText()
                    + " · " + root.path("location").asText()
                    + "：「" + root.path("snippet").asText() + "」";
        } catch (Exception ex) {
            return "读取文档失败。";
        }
    }

    private String extractFactSentence(String content, String question) {
        if (content == null || content.isBlank()) {
            return "";
        }
        String best = null;
        int bestScore = 0;
        for (String raw : content.split("[\\n。！？]")) {
            String line = raw.replaceFirst("^#+\\s*", "").trim();
            if (line.length() < 2) {
                continue;
            }
            int score = 0;
            String lower = line.toLowerCase();
            for (String token : questionTokens(question)) {
                if (lower.contains(token.toLowerCase())) {
                    score += token.length();
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = line;
            }
        }
        if (best != null) {
            return best.endsWith("。") ? best : best + "。";
        }
        String compact = content.replaceAll("\\s+", " ").trim();
        return compact.length() <= 80 ? compact : compact.substring(0, 80) + "…";
    }

    private List<String> questionTokens(String question) {
        List<String> tokens = new ArrayList<>();
        if (question == null) {
            return tokens;
        }
        StringBuilder latin = new StringBuilder();
        StringBuilder cjk = new StringBuilder();
        for (int i = 0; i < question.length(); i++) {
            char ch = question.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9')) {
                flushCjkTokens(cjk, tokens);
                latin.append(Character.toLowerCase(ch));
            } else if (ch >= 0x4E00 && ch <= 0x9FFF) {
                flushLatinToken(latin, tokens);
                cjk.append(ch);
            } else {
                flushLatinToken(latin, tokens);
                flushCjkTokens(cjk, tokens);
            }
        }
        flushLatinToken(latin, tokens);
        flushCjkTokens(cjk, tokens);
        return tokens;
    }

    private void flushLatinToken(StringBuilder latin, List<String> tokens) {
        if (!latin.isEmpty()) {
            tokens.add(latin.toString());
            latin.setLength(0);
        }
    }

    private void flushCjkTokens(StringBuilder cjk, List<String> tokens) {
        if (cjk.length() >= 2) {
            for (int i = 0; i + 1 < cjk.length(); i++) {
                tokens.add(cjk.substring(i, i + 2));
            }
        } else if (cjk.length() == 1) {
            tokens.add(cjk.toString());
        }
        cjk.setLength(0);
    }

    private String enrichQuery(String question, List<ChatMessage> history) {
        if (history == null || history.isEmpty()) {
            return question;
        }
        boolean followUp = question.contains("那")
                || question.contains("刚才")
                || question.contains("这个")
                || question.contains("上面")
                || question.contains("他还")
                || question.contains("她还");
        if (!followUp) {
            return question;
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            ChatMessage message = history.get(i);
            if ("user".equals(message.getRole())) {
                return message.getContent() + " " + question;
            }
        }
        return question;
    }

    private Intent classify(String question) {
        String q = question.toLowerCase(Locale.ROOT);
        if (containsAny(q, "有哪些文档", "列出文档", "文档列表", "上传了哪些", "list documents")) {
            return Intent.LIST;
        }
        if (containsAny(q, "总结", "摘要", "概括", "summarize")) {
            return Intent.SUMMARIZE;
        }
        if (containsAny(q, "比较", "对比", "区别", "compare")) {
            return Intent.COMPARE;
        }
        if (containsAny(q, "阅读", "打开文档", "读一下", "第") && containsAny(q, "页", "块", "段")) {
            return Intent.READ;
        }
        return Intent.SEARCH;
    }

    private boolean containsAny(String text, String... needles) {
        for (String needle : needles) {
            if (text.contains(needle.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private DocumentView matchDocument(String question) {
        List<DocumentView> matched = matchDocuments(question);
        return matched.isEmpty() ? null : matched.get(0);
    }

    private List<DocumentView> matchDocuments(String question) {
        List<DocumentView> matched = new ArrayList<>();
        for (DocumentView document : documentService.listDocuments()) {
            String filename = document.filename();
            String stem = filename.contains(".") ? filename.substring(0, filename.lastIndexOf('.')) : filename;
            if (question.contains(filename) || question.contains(stem)) {
                matched.add(document);
            }
        }
        return matched;
    }

    private Integer extractPage(String question) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("第\\s*(\\d+)\\s*页").matcher(question);
        if (matcher.find()) {
            return Integer.parseInt(matcher.group(1));
        }
        return null;
    }

    private ExecutedTool call(String toolName, ObjectNode args) {
        long start = System.nanoTime();
        String argumentsJson;
        try {
            argumentsJson = objectMapper.writeValueAsString(args);
        } catch (Exception ex) {
            argumentsJson = "{}";
        }
        ToolResult result = tools.execute(toolName, argumentsJson);
        long durationMs = Math.max(1, (System.nanoTime() - start) / 1_000_000);
        return new ExecutedTool(toolName, argumentsJson, result, durationMs);
    }

    private ObjectNode obj(String key, String value) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put(key, value);
        return node;
    }

    private List<SearchHit> hitsOf(ExecutedTool tool) {
        if (tool == null || !tool.result.success()) {
            return List.of();
        }
        return tools.parseSearchHits(tool.result.content());
    }

    private List<ToolTraceView> toViews(List<ExecutedTool> executed) {
        List<ToolTraceView> views = new ArrayList<>();
        for (int i = 0; i < executed.size(); i++) {
            ExecutedTool item = executed.get(i);
            views.add(new ToolTraceView(
                    i + 1,
                    item.toolName,
                    item.argumentsJson,
                    item.result.success() ? item.result.content() : "",
                    item.result.success(),
                    item.result.errorMessage(),
                    item.durationMs
            ));
        }
        return views;
    }

    private enum Intent {
        SEARCH, LIST, SUMMARIZE, COMPARE, READ
    }

    private record ExecutedTool(String toolName, String argumentsJson, ToolResult result, long durationMs) {
    }
}
