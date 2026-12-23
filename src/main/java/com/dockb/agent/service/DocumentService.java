package com.dockb.agent.service;

import com.dockb.agent.chunk.ChunkingService;
import com.dockb.agent.config.AppProperties;
import com.dockb.agent.domain.DocumentChunk;
import com.dockb.agent.domain.DocumentEntity;
import com.dockb.agent.dto.DocumentView;
import com.dockb.agent.parser.ParsedDocument;
import com.dockb.agent.parser.ParserRegistry;
import com.dockb.agent.repo.DocumentChunkRepository;
import com.dockb.agent.repo.DocumentRepository;
import com.dockb.agent.retrieval.Bm25Retriever;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class DocumentService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "docx", "md", "markdown", "txt");

    private final AppProperties properties;
    private final DocumentRepository documentRepository;
    private final DocumentChunkRepository chunkRepository;
    private final ParserRegistry parserRegistry;
    private final ChunkingService chunkingService;
    private final Bm25Retriever retriever;
    private final CacheService cacheService;
    private final ObjectMapper objectMapper;

    public DocumentService(
            AppProperties properties,
            DocumentRepository documentRepository,
            DocumentChunkRepository chunkRepository,
            ParserRegistry parserRegistry,
            ChunkingService chunkingService,
            Bm25Retriever retriever,
            CacheService cacheService,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.documentRepository = documentRepository;
        this.chunkRepository = chunkRepository;
        this.parserRegistry = parserRegistry;
        this.chunkingService = chunkingService;
        this.retriever = retriever;
        this.cacheService = cacheService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public DocumentView upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择要上传的文件");
        }
        String originalFilename = sanitizeFilename(file.getOriginalFilename());
        String extension = extensionOf(originalFilename);
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的文件类型。仅支持 PDF、Word（.docx）、Markdown 和纯文本。");
        }
        if (file.getSize() > properties.getMaxFileSizeBytes()) {
            throw new IllegalArgumentException("文件过大，最大允许 " + readableSize(properties.getMaxFileSizeBytes()) + "。");
        }
        validateMagic(file, extension);

        String id = UUID.randomUUID().toString();
        Path directory = Path.of(properties.getUploadDir(), id);
        Path stored = directory.resolve(originalFilename);
        try {
            Files.createDirectories(directory);
            try (InputStream input = file.getInputStream()) {
                Files.copy(input, stored, StandardCopyOption.REPLACE_EXISTING);
            }
            ParsedDocument parsed = parserRegistry.requireParser(extension).parse(stored);
            if (parsed.fullText() == null || parsed.fullText().isBlank()) {
                throw new IllegalArgumentException("未能从文件中解析出文本内容。");
            }
            List<ChunkingService.TextChunk> chunks = chunkingService.chunk(parsed);
            if (chunks.isEmpty()) {
                throw new IllegalArgumentException("文档切分后没有可用文本块。");
            }

            DocumentEntity entity = new DocumentEntity();
            entity.setId(id);
            entity.setOriginalFilename(originalFilename);
            entity.setStoredPath(stored.toAbsolutePath().toString());
            entity.setContentType(file.getContentType());
            entity.setFileSize(file.getSize());
            entity.setParsedText(parsed.fullText());
            entity.setChunkCount(chunks.size());
            entity.setCreatedAt(Instant.now());
            documentRepository.save(entity);

            for (ChunkingService.TextChunk chunk : chunks) {
                DocumentChunk row = new DocumentChunk();
                row.setId(UUID.randomUUID().toString());
                row.setDocumentId(id);
                row.setChunkIndex(chunk.chunkIndex());
                row.setPageNumber(chunk.pageNumber());
                row.setLocationLabel(chunk.locationLabel());
                row.setContent(chunk.content());
                chunkRepository.save(row);
            }
            retriever.rebuild();
            cacheService.evictDocumentList();
            return toView(entity);
        } catch (IllegalArgumentException ex) {
            deleteQuietly(directory);
            throw ex;
        } catch (IOException ex) {
            deleteQuietly(directory);
            throw new IllegalArgumentException("文件解析失败：" + ex.getMessage());
        }
    }

    public List<DocumentView> listDocuments() {
        String cached = cacheService.getDocumentList();
        if (cached != null) {
            try {
                return objectMapper.readValue(cached, new TypeReference<>() {
                });
            } catch (IOException ignored) {
                cacheService.evictDocumentList();
            }
        }
        List<DocumentView> views = documentRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::toView)
                .toList();
        try {
            cacheService.putDocumentList(objectMapper.writeValueAsString(views));
        } catch (IOException ignored) {
            // 缓存失败不影响列表返回
        }
        return views;
    }

    public DocumentEntity requireDocument(String id) {
        return documentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("文档不存在：" + id));
    }

    public DocumentEntity findByNameOrId(String nameOrId) {
        if (nameOrId == null || nameOrId.isBlank()) {
            throw new IllegalArgumentException("请提供文档名称或编号");
        }
        return documentRepository.findById(nameOrId)
                .or(() -> documentRepository.findByOriginalFilename(nameOrId))
                .or(() -> documentRepository.findAll().stream()
                        .filter(doc -> doc.getOriginalFilename().contains(nameOrId)
                                || stripExtension(doc.getOriginalFilename()).contains(nameOrId))
                        .findFirst())
                .orElseThrow(() -> new IllegalArgumentException("找不到文档：" + nameOrId));
    }

    public List<DocumentChunk> chunksOf(String documentId) {
        return chunkRepository.findByDocumentIdOrderByChunkIndexAsc(documentId);
    }

    @Transactional
    public void delete(String id) {
        DocumentEntity entity = requireDocument(id);
        chunkRepository.deleteByDocumentId(id);
        documentRepository.delete(entity);
        deleteQuietly(Path.of(properties.getUploadDir(), id));
        retriever.rebuild();
        cacheService.evictDocumentList();
    }

    public int count() {
        return (int) documentRepository.count();
    }

    private DocumentView toView(DocumentEntity entity) {
        return new DocumentView(
                entity.getId(),
                entity.getOriginalFilename(),
                entity.getContentType(),
                entity.getFileSize(),
                entity.getChunkCount(),
                entity.getCreatedAt()
        );
    }

    private String sanitizeFilename(String filename) {
        if (filename == null || filename.isBlank()) {
            throw new IllegalArgumentException("文件名不能为空");
        }
        String name = Path.of(filename).getFileName().toString().trim();
        if (name.isBlank() || name.contains("..")) {
            throw new IllegalArgumentException("文件名不合法");
        }
        return name;
    }

    private String extensionOf(String filename) {
        int index = filename.lastIndexOf('.');
        if (index < 0 || index == filename.length() - 1) {
            return "";
        }
        return filename.substring(index + 1).toLowerCase(Locale.ROOT);
    }

    private String stripExtension(String filename) {
        int index = filename.lastIndexOf('.');
        return index < 0 ? filename : filename.substring(0, index);
    }

    private void validateMagic(MultipartFile file, String extension) {
        try {
            byte[] header = file.getBytes();
            if (header.length == 0) {
                throw new IllegalArgumentException("文件内容为空");
            }
            switch (extension) {
                case "pdf" -> {
                    if (header.length < 4 || header[0] != '%' || header[1] != 'P' || header[2] != 'D' || header[3] != 'F') {
                        throw new IllegalArgumentException("文件内容不是有效的 PDF。");
                    }
                }
                case "docx" -> {
                    if (header.length < 2 || header[0] != 'P' || header[1] != 'K') {
                        throw new IllegalArgumentException("文件内容不是有效的 Word（.docx）文档。");
                    }
                }
                case "txt", "md", "markdown" -> {
                    // 文本文件不做魔数校验
                }
                default -> throw new IllegalArgumentException("不支持的文件类型。仅支持 PDF、Word（.docx）、Markdown 和纯文本。");
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("读取上传文件失败");
        }
    }

    private String readableSize(long bytes) {
        if (bytes >= 1024 * 1024) {
            return (bytes / 1024 / 1024) + " MB";
        }
        return Math.max(1, bytes / 1024) + " KB";
    }

    private void deleteQuietly(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (var walk = Files.walk(path)) {
            walk.sorted((a, b) -> b.compareTo(a)).forEach(item -> {
                try {
                    Files.deleteIfExists(item);
                } catch (IOException ignored) {
                    // 清理失败不影响主流程
                }
            });
        } catch (IOException ignored) {
            // 清理失败不影响主流程
        }
    }
}
