package com.dockb.agent;

import com.dockb.agent.dto.ChatTurnResponse;
import com.dockb.agent.dto.SessionView;
import com.dockb.agent.service.ChatService;
import com.dockb.agent.service.DocumentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class DemoAgentLoopTest {

    @Autowired
    private DocumentService documentService;

    @Autowired
    private ChatService chatService;

    @Test
    void demoModeAnswersWithCitationsAndToolTrace() {
        documentService.upload(new MockMultipartFile(
                "file",
                "实习手册.md",
                "text/markdown",
                """
                        # 星河科技实习手册
                        公司名称：星河科技。
                        实习津贴：每日 180 元。
                        上班时间：工作日 9:30 至 18:30。
                        导师：陈工。
                        """.getBytes(StandardCharsets.UTF_8)
        ));

        SessionView session = chatService.createSession();
        ChatTurnResponse response = chatService.ask(session.id(), "实习津贴是多少？");

        assertTrue(response.demoMode());
        assertTrue(response.answer().contains("180"));
        assertTrue(response.answer().contains("实习津贴"));
        assertFalse(response.citations().isEmpty());
        assertTrue(response.citations().get(0).snippet().contains("180"));
        assertTrue(response.citations().get(0).documentName().contains("实习手册"));
        assertFalse(response.toolTraces().isEmpty());
        assertTrue(response.toolTraces().stream().anyMatch(trace -> "search_knowledge_base".equals(trace.toolName())));
        assertTrue(response.toolTraces().stream().allMatch(trace -> trace.durationMs() >= 0));
        assertTrue(response.toolTraces().size() >= 2);
    }

    @Test
    void unknownQuestionIsRejectedInsteadOfInvented() {
        documentService.upload(new MockMultipartFile(
                "file",
                "实习手册.md",
                "text/markdown",
                "实习津贴：每日 180 元。导师：陈工。".getBytes(StandardCharsets.UTF_8)
        ));
        SessionView session = chatService.createSession();
        ChatTurnResponse response = chatService.ask(session.id(), "公司股票代码是什么？");
        assertTrue(response.demoMode());
        assertTrue(response.answer().contains("没有找到"));
        assertTrue(response.citations().isEmpty());
        assertTrue(response.toolTraces().stream().anyMatch(trace -> "search_knowledge_base".equals(trace.toolName())));
    }

    @Test
    void laterUnrelatedQuestionIsNotAnsweredFromPreviousTurn() {
        documentService.upload(new MockMultipartFile(
                "file",
                "实习手册.md",
                "text/markdown",
                "实习津贴：每日 180 元。导师：陈工。".getBytes(StandardCharsets.UTF_8)
        ));
        SessionView session = chatService.createSession();
        chatService.ask(session.id(), "实习津贴是多少？");
        ChatTurnResponse response = chatService.ask(session.id(), "公司股票代码是什么？");
        assertTrue(response.answer().contains("没有找到"));
        assertTrue(response.citations().isEmpty());
    }

    @Test
    void sessionKeepsMultiTurnMemory() {
        SessionView session = chatService.createSession();
        chatService.ask(session.id(), "有哪些文档？");
        SessionView loaded = chatService.getSession(session.id());
        assertTrue(loaded.messages().size() >= 2);
        assertTrue(loaded.messages().stream().anyMatch(message -> "user".equals(message.role())));
        assertTrue(loaded.messages().stream().anyMatch(message -> "assistant".equals(message.role())));
    }
}
