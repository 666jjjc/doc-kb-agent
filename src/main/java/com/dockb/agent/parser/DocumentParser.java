package com.dockb.agent.parser;

import java.io.IOException;
import java.nio.file.Path;

public interface DocumentParser {

    boolean supports(String extension);

    ParsedDocument parse(Path file) throws IOException;
}
