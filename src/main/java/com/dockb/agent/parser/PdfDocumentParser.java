package com.dockb.agent.parser;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class PdfDocumentParser implements DocumentParser {

    @Override
    public boolean supports(String extension) {
        return "pdf".equals(extension.toLowerCase(Locale.ROOT));
    }

    @Override
    public ParsedDocument parse(Path file) throws IOException {
        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            List<ParsedDocument.ParsedPage> pages = new ArrayList<>();
            StringBuilder fullText = new StringBuilder();
            int pageCount = document.getNumberOfPages();
            for (int page = 1; page <= pageCount; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = stripper.getText(document);
                if (pageText == null) {
                    pageText = "";
                }
                pages.add(new ParsedDocument.ParsedPage(page, pageText));
                if (!fullText.isEmpty()) {
                    fullText.append("\n\n");
                }
                fullText.append(pageText.trim());
            }
            return new ParsedDocument(fullText.toString(), pages);
        }
    }
}
