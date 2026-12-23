package com.dockb.agent.parser;

import java.util.List;

public record ParsedDocument(String fullText, List<ParsedPage> pages) {

    public record ParsedPage(Integer pageNumber, String text) {
    }
}
