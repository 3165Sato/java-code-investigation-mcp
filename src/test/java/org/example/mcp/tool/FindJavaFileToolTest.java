package org.example.mcp.tool;

import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.service.JavaFileSearchService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FindJavaFileToolTest {
    @TempDir
    Path projectRoot;

    @Test
    void formatsSuccessfulToolResult() throws IOException {
        Path file = projectRoot.resolve("src/DbInvoice.java");
        Files.createDirectories(file.getParent());
        Files.createFile(file);
        McpSchema.CallToolResult result = tool().execute(Map.of("fileName", "DbInvoice.java"));
        assertFalse(result.isError());
        assertTrue(result.content().get(0) instanceof McpSchema.TextContent);
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertTrue(text.contains("fileName=DbInvoice.java"));
        assertTrue(text.contains("found=true"));
        assertTrue(text.contains("- src/DbInvoice.java"));
        assertTrue(result.structuredContent() instanceof Map<?, ?>);
    }

    @Test
    void reportsInvalidToolInputAsToolError() {
        McpSchema.CallToolResult result = tool().execute(Map.of("fileName", "../DbInvoice.java"));
        assertTrue(result.isError());
        assertTrue(((McpSchema.TextContent) result.content().get(0)).text().contains("must not contain a path"));
    }

    private FindJavaFileTool tool() {
        return new FindJavaFileTool(new JavaFileSearchService(projectRoot));
    }
}
