package com.dockb.agent;

import com.dockb.agent.dto.SearchHit;
import com.dockb.agent.retrieval.Bm25Retriever;
import com.dockb.agent.service.DocumentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class RetrievalCitationTest {

    @Autowired
    private DocumentService documentService;

    @Autowired
    private Bm25Retriever retriever;

    @Test
    void retrievalReturnsDocumentNameAndLocation() {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "实习手册.md",
                "text/markdown",
                """
                        # 星河科技实习手册
                        实习津贴：每日 180 元。
                        上班时间：工作日 9:30 至 18:30。
                        导师：陈工。
                        """.getBytes(StandardCharsets.UTF_8)
        );
        documentService.upload(file);

        List<SearchHit> hits = retriever.searchRelevant("实习津贴是多少", 5);
        assertFalse(hits.isEmpty());
        SearchHit top = hits.get(0);
        assertEquals("实习手册.md", top.documentName());
        assertTrue(top.location().contains("块") || top.location().contains("页"));
        assertTrue(top.snippet().contains("180") || top.content().contains("180"));
        assertTrue(top.chunkIndex() >= 0);
    }
}
