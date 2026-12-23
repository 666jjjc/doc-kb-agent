package com.dockb.agent.parser;

import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ParserRegistry {

    private final List<DocumentParser> parsers;

    public ParserRegistry(List<DocumentParser> parsers) {
        this.parsers = parsers;
    }

    public DocumentParser requireParser(String extension) {
        return parsers.stream()
                .filter(parser -> parser.supports(extension))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("不支持的文件类型：" + extension));
    }
}
