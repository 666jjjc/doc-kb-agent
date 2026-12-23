package com.dockb.agent;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UploadValidationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void rejectsUnsupportedFileType() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "notes.exe",
                "application/octet-stream",
                "not-a-document".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/documents").file(file))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("不支持的文件类型")));
    }

    @Test
    void rejectsOversizedFile() throws Exception {
        byte[] payload = new byte[70_000];
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "big.txt",
                "text/plain",
                payload
        );
        mockMvc.perform(multipart("/api/documents").file(file))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("文件过大")));
    }

    @Test
    void acceptsMarkdownUpload() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "手册.md",
                "text/markdown",
                "实习津贴：每日 180 元。".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/documents").file(file))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.filename").value("手册.md"))
                .andExpect(jsonPath("$.chunkCount").value(1));
    }
}
