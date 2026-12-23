package com.dockb.agent.parser;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class TextDocumentParser implements DocumentParser {

    private static final Set<String> EXTENSIONS = Set.of("txt", "md", "markdown");

    @Override
    public boolean supports(String extension) {
        return EXTENSIONS.contains(extension.toLowerCase(Locale.ROOT));
    }

    @Override
    public ParsedDocument parse(Path file) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8).replace("\uFEFF", "");
        return new ParsedDocument(text, List.of(new ParsedDocument.ParsedPage(null, text)));
    }
}
