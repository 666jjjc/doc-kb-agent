package com.dockb.agent.tool;

public record ToolResult(boolean success, String content, String errorMessage) {

    public static ToolResult ok(String content) {
        return new ToolResult(true, content, null);
    }

    public static ToolResult fail(String errorMessage) {
        return new ToolResult(false, "", errorMessage);
    }
}
