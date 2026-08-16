package org.example.mcp.tool;

import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.service.JavaFileSearchService;
import org.example.mcp.service.TargetUsageSearchService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FindTargetUsagesToolTest {

    @TempDir
    Path projectRoot;

    @Test
    void returnsStructuredUsageMatches() throws IOException {
        Path file = projectRoot.resolve("src/Sample.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Sample { private String status; }", StandardCharsets.UTF_8);

        McpSchema.CallToolResult result = tool().execute(Map.of("target", "status"));

        assertFalse(result.isError());
        Map<?, ?> structured = (Map<?, ?>) result.structuredContent();
        assertEquals(true, structured.get("found"));
        assertEquals(1, structured.get("count"));
        List<?> matches = (List<?>) structured.get("matches");
        Map<?, ?> match = (Map<?, ?>) matches.get(0);
        assertEquals("FIELD", match.get("usageType"));
        assertEquals("EXACT", match.get("matchType"));
        assertEquals("status", match.get("matchedText"));
    }

    @Test
    void returnsAbsenceAsNormalToolResult() {
        McpSchema.CallToolResult result = tool().execute(Map.of("target", "notPresent"));

        assertFalse(result.isError());
        Map<?, ?> structured = (Map<?, ?>) result.structuredContent();
        assertEquals(false, structured.get("found"));
        assertEquals(0, structured.get("count"));
    }

    @Test
    void rejectsBlankTargetAsToolError() {
        McpSchema.CallToolResult result = tool().execute(Map.of("target", "  "));

        assertTrue(result.isError());
    }

    private FindTargetUsagesTool tool() {
        JavaFileSearchService fileSearchService = new JavaFileSearchService(projectRoot);
        return new FindTargetUsagesTool(new TargetUsageSearchService(fileSearchService));
    }
}
