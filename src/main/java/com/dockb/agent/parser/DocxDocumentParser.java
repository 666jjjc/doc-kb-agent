package com.dockb.agent.parser;

import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

@Component
public class DocxDocumentParser implements DocumentParser {

    @Override
    public boolean supports(String extension) {
        return "docx".equals(extension.toLowerCase(Locale.ROOT));
    }

    @Override
    public ParsedDocument parse(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file);
             XWPFDocument document = new XWPFDocument(input);
             XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
            String text = extractor.getText();
            if (text == null) {
                text = "";
            }
            return new ParsedDocument(text, List.of(new ParsedDocument.ParsedPage(null, text)));
        }
    }
}
