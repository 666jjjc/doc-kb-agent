package com.dockb.agent;

import com.dockb.agent.chunk.ChunkingService;
import com.dockb.agent.config.AppProperties;
import com.dockb.agent.parser.ParsedDocument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkingServiceTest {

    private final ChunkingService chunkingService = new ChunkingService(properties());

    @Test
    void splitsLongTextIntoOverlappingChunks() {
        String text = "段落一。" + "甲".repeat(400) + "\n段落二。" + "乙".repeat(400);
        List<String> chunks = chunkingService.splitText(text);
        assertTrue(chunks.size() >= 2);
        assertTrue(chunks.get(0).length() <= 700);
        assertFalse(chunks.get(0).isBlank());
    }

    @Test
    void keepsPdfPageNumberOnChunks() {
        ParsedDocument parsed = new ParsedDocument(
                "第一页内容\n\n第二页内容",
                List.of(
                        new ParsedDocument.ParsedPage(1, "第一页：入职当天需携带身份证。"),
                        new ParsedDocument.ParsedPage(2, "第二页：门禁卡在前台领取。")
                )
        );
        List<ChunkingService.TextChunk> chunks = chunkingService.chunk(parsed);
        assertEquals(2, chunks.size());
        assertEquals(1, chunks.get(0).pageNumber());
        assertEquals("第 1 页", chunks.get(0).locationLabel());
        assertEquals(2, chunks.get(1).pageNumber());
        assertEquals("第 2 页", chunks.get(1).locationLabel());
    }

    @Test
    void shortTextBecomesSingleChunk() {
        List<String> chunks = chunkingService.splitText("实习津贴：每日 180 元。");
        assertEquals(1, chunks.size());
        assertEquals("实习津贴：每日 180 元。", chunks.get(0));
    }

    private static AppProperties properties() {
        AppProperties properties = new AppProperties();
        properties.setChunkSize(700);
        properties.setChunkOverlap(80);
        return properties;
    }
}
