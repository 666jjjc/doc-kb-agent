package com.dockb.agent.retrieval;

import com.dockb.agent.domain.DocumentChunk;
import com.dockb.agent.domain.DocumentEntity;
import com.dockb.agent.dto.SearchHit;
import com.dockb.agent.repo.DocumentChunkRepository;
import com.dockb.agent.repo.DocumentRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantReadWriteLock;

@Service
public class Bm25Retriever {

    private static final double K1 = 1.2;
    private static final double B = 0.75;

    private final DocumentRepository documentRepository;
    private final DocumentChunkRepository chunkRepository;
    private final Tokenizer tokenizer;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    private List<IndexedChunk> indexedChunks = List.of();
    private Map<String, Integer> documentFrequency = Map.of();
    private double averageLength = 1.0;

    public Bm25Retriever(
            DocumentRepository documentRepository,
            DocumentChunkRepository chunkRepository,
            Tokenizer tokenizer
    ) {
        this.documentRepository = documentRepository;
        this.chunkRepository = chunkRepository;
        this.tokenizer = tokenizer;
    }

    @PostConstruct
    public void rebuild() {
        Map<String, String> names = new HashMap<>();
        for (DocumentEntity document : documentRepository.findAll()) {
            names.put(document.getId(), document.getOriginalFilename());
        }
        List<IndexedChunk> next = new ArrayList<>();
        Map<String, Integer> df = new HashMap<>();
        long totalLength = 0;
        for (DocumentChunk chunk : chunkRepository.findAll()) {
            List<String> tokens = tokenizer.tokenize(chunk.getContent());
            Map<String, Integer> tf = termFrequency(tokens);
            IndexedChunk indexed = new IndexedChunk(
                    chunk.getId(),
                    chunk.getDocumentId(),
                    names.getOrDefault(chunk.getDocumentId(), "未知文档"),
                    chunk.getChunkIndex(),
                    chunk.getPageNumber(),
                    chunk.getLocationLabel(),
                    chunk.getContent(),
                    tf,
                    Math.max(tokens.size(), 1)
            );
            next.add(indexed);
            totalLength += indexed.length;
            for (String term : tf.keySet()) {
                df.merge(term, 1, Integer::sum);
            }
        }
        lock.writeLock().lock();
        try {
            this.indexedChunks = List.copyOf(next);
            this.documentFrequency = Map.copyOf(df);
            this.averageLength = next.isEmpty() ? 1.0 : (double) totalLength / next.size();
        } finally {
            lock.writeLock().unlock();
        }
    }

    public List<SearchHit> search(String query, int topK) {
        List<String> queryTokens = tokenizer.tokenize(query);
        if (queryTokens.isEmpty()) {
            return List.of();
        }
        lock.readLock().lock();
        try {
            int n = indexedChunks.size();
            if (n == 0) {
                return List.of();
            }
            List<SearchHit> hits = new ArrayList<>();
            for (IndexedChunk chunk : indexedChunks) {
                double score = score(queryTokens, chunk, n);
                if (score <= 0) {
                    continue;
                }
                hits.add(new SearchHit(
                        chunk.documentId,
                        chunk.documentName,
                        chunk.chunkIndex,
                        chunk.pageNumber,
                        chunk.locationLabel,
                        snippet(chunk.content, query),
                        chunk.content,
                        score
                ));
            }
            hits.sort(Comparator.comparingDouble(SearchHit::score).reversed());
            if (hits.size() > topK) {
                return List.copyOf(hits.subList(0, topK));
            }
            return List.copyOf(hits);
        } finally {
            lock.readLock().unlock();
        }
    }

    public List<SearchHit> searchRelevant(String query, int topK) {
        List<SearchHit> hits = search(query, Math.max(topK, 8));
        List<String> contentTokens = tokenizer.contentTokens(query);
        List<SearchHit> relevant = new ArrayList<>();
        for (SearchHit hit : hits) {
            if (isRelevant(hit, contentTokens)) {
                relevant.add(hit);
            }
            if (relevant.size() >= topK) {
                break;
            }
        }
        return relevant;
    }

    public boolean isRelevant(SearchHit hit, List<String> contentTokens) {
        if (contentTokens.isEmpty()) {
            return hit.score() > 0;
        }
        String haystack = hit.content().toLowerCase();
        int matched = 0;
        for (String token : contentTokens) {
            if (haystack.contains(token.toLowerCase())) {
                matched++;
            }
        }
        if (matched == 0) {
            return false;
        }
        double coverage = (double) matched / contentTokens.size();
        if (contentTokens.size() == 1) {
            return matched == 1 && hit.score() > 0.2;
        }
        return coverage >= 0.4 || (matched >= 2 && coverage >= 0.34);
    }

    public String snippet(String content, String query) {
        if (content == null) {
            return "";
        }
        List<String> tokens = tokenizer.contentTokens(query);
        String bestLine = bestMatchingLine(content, tokens);
        String compact = (bestLine == null ? content : bestLine).replaceAll("\\s+", " ").trim();
        int index = -1;
        for (String token : tokens) {
            index = compact.toLowerCase().indexOf(token.toLowerCase());
            if (index >= 0) {
                break;
            }
        }
        if (index < 0) {
            return compact.length() <= 90 ? compact : compact.substring(0, 90) + "…";
        }
        int start = Math.max(0, index - 24);
        int end = Math.min(compact.length(), index + 66);
        String snippet = compact.substring(start, end).trim();
        if (start > 0) {
            snippet = "…" + snippet;
        }
        if (end < compact.length()) {
            snippet = snippet + "…";
        }
        return snippet;
    }

    public String bestMatchingLine(String content, String query) {
        return bestMatchingLine(content, tokenizer.contentTokens(query));
    }

    private String bestMatchingLine(String content, List<String> tokens) {
        if (content == null || content.isBlank()) {
            return null;
        }
        String best = null;
        int bestScore = 0;
        for (String raw : content.split("\\R")) {
            String line = raw.replaceFirst("^#+\\s*", "").trim();
            if (line.isEmpty()) {
                continue;
            }
            int score = 0;
            String lower = line.toLowerCase();
            for (String token : tokens) {
                if (lower.contains(token.toLowerCase())) {
                    score += token.length();
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = line;
            }
        }
        return bestScore > 0 ? best : null;
    }

    private double score(List<String> queryTokens, IndexedChunk chunk, int n) {
        double score = 0;
        Set<String> seen = new HashSet<>();
        for (String term : queryTokens) {
            if (!seen.add(term)) {
                continue;
            }
            int tf = chunk.termFrequency.getOrDefault(term, 0);
            if (tf == 0) {
                continue;
            }
            int df = documentFrequency.getOrDefault(term, 0);
            double idf = Math.log(1 + (n - df + 0.5) / (df + 0.5));
            double denom = tf + K1 * (1 - B + B * chunk.length / averageLength);
            score += idf * (tf * (K1 + 1)) / denom;
        }
        return score;
    }

    private Map<String, Integer> termFrequency(List<String> tokens) {
        Map<String, Integer> tf = new HashMap<>();
        for (String token : tokens) {
            tf.merge(token, 1, Integer::sum);
        }
        return tf;
    }

    private record IndexedChunk(
            String chunkId,
            String documentId,
            String documentName,
            int chunkIndex,
            Integer pageNumber,
            String locationLabel,
            String content,
            Map<String, Integer> termFrequency,
            int length
    ) {
    }
}
