package com.dockb.agent.chunk;

import com.dockb.agent.config.AppProperties;
import com.dockb.agent.parser.ParsedDocument;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class ChunkingService {

    private final AppProperties properties;

    public ChunkingService(AppProperties properties) {
        this.properties = properties;
    }

    public List<TextChunk> chunk(ParsedDocument parsed) {
        List<TextChunk> chunks = new ArrayList<>();
        int index = 0;
        for (ParsedDocument.ParsedPage page : parsed.pages()) {
            List<String> pieces = splitText(page.text());
            for (String piece : pieces) {
                String location = page.pageNumber() == null
                        ? "第 " + (index + 1) + " 块"
                        : "第 " + page.pageNumber() + " 页";
                chunks.add(new TextChunk(index, page.pageNumber(), location, piece));
                index++;
            }
        }
        return chunks;
    }

    public List<String> splitText(String text) {
        String normalized = text == null ? "" : text.replace("\r\n", "\n").trim();
        if (normalized.isEmpty()) {
            return List.of();
        }
        int chunkSize = Math.max(120, properties.getChunkSize());
        int overlap = Math.max(0, Math.min(properties.getChunkOverlap(), chunkSize / 3));
        if (normalized.length() <= chunkSize) {
            return List.of(normalized);
        }

        List<String> paragraphs = splitParagraphs(normalized);
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String paragraph : paragraphs) {
            if (paragraph.length() > chunkSize) {
                if (!current.isEmpty()) {
                    chunks.add(current.toString().trim());
                    current.setLength(0);
                }
                chunks.addAll(splitLongParagraph(paragraph, chunkSize, overlap));
                continue;
            }
            if (current.length() + paragraph.length() + 1 > chunkSize && !current.isEmpty()) {
                chunks.add(current.toString().trim());
                String tail = overlapTail(current.toString(), overlap);
                current.setLength(0);
                if (!tail.isBlank()) {
                    current.append(tail).append('\n');
                }
            }
            if (!current.isEmpty()) {
                current.append('\n');
            }
            current.append(paragraph);
        }
        if (!current.isEmpty()) {
            chunks.add(current.toString().trim());
        }
        return chunks.stream().filter(item -> !item.isBlank()).toList();
    }

    private List<String> splitParagraphs(String text) {
        String[] raw = text.split("\\n+");
        List<String> paragraphs = new ArrayList<>();
        for (String item : raw) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty()) {
                paragraphs.add(trimmed);
            }
        }
        if (paragraphs.isEmpty()) {
            paragraphs.add(text);
        }
        return paragraphs;
    }

    private List<String> splitLongParagraph(String paragraph, int chunkSize, int overlap) {
        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < paragraph.length()) {
            int end = Math.min(paragraph.length(), start + chunkSize);
            chunks.add(paragraph.substring(start, end).trim());
            if (end >= paragraph.length()) {
                break;
            }
            start = Math.max(end - overlap, start + 1);
        }
        return chunks;
    }

    private String overlapTail(String text, int overlap) {
        if (overlap <= 0 || text.length() <= overlap) {
            return text;
        }
        return text.substring(text.length() - overlap);
    }

    public record TextChunk(int chunkIndex, Integer pageNumber, String locationLabel, String content) {
    }
}
