package com.dockb.agent.service;

import com.dockb.agent.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class CacheService {

    private static final Logger log = LoggerFactory.getLogger(CacheService.class);
    private static final String DOCUMENT_LIST_KEY = "dockb:documents";

    private final AppProperties properties;
    private final ObjectProvider<StringRedisTemplate> redisTemplate;

    public CacheService(AppProperties properties, ObjectProvider<StringRedisTemplate> redisTemplate) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
    }

    public String getDocumentList() {
        StringRedisTemplate redis = redis();
        if (redis == null) {
            return null;
        }
        try {
            return redis.opsForValue().get(DOCUMENT_LIST_KEY);
        } catch (RuntimeException ex) {
            log.warn("读取 Redis 文档缓存失败，改为查询数据库: {}", ex.getMessage());
            return null;
        }
    }

    public void putDocumentList(String json) {
        StringRedisTemplate redis = redis();
        if (redis == null) {
            return;
        }
        try {
            redis.opsForValue().set(DOCUMENT_LIST_KEY, json, Duration.ofMinutes(10));
        } catch (RuntimeException ex) {
            log.warn("写入 Redis 文档缓存失败: {}", ex.getMessage());
        }
    }

    public void evictDocumentList() {
        StringRedisTemplate redis = redis();
        if (redis == null) {
            return;
        }
        try {
            redis.delete(DOCUMENT_LIST_KEY);
        } catch (RuntimeException ex) {
            log.warn("清理 Redis 文档缓存失败: {}", ex.getMessage());
        }
    }

    private StringRedisTemplate redis() {
        if (!properties.isRedisEnabled()) {
            return null;
        }
        return redisTemplate.getIfAvailable();
    }
}
