package org.example.mcp.tool;

import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.service.JavaFileSearchService;
import org.example.mcp.service.JavaMethodInspectionService;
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

class InspectMethodToolTest {

    @TempDir
    Path projectRoot;

    @Test
    void returnsStructuredInspectionContent() throws IOException {
        Path file = projectRoot.resolve("src/Sample.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Sample { void run() { worker.execute(); } }", StandardCharsets.UTF_8);

        McpSchema.CallToolResult result = tool().execute(Map.of(
                "fileName", "Sample.java",
                "methodName", "run"));

        assertFalse(result.isError());
        Map<?, ?> structured = (Map<?, ?>) result.structuredContent();
        assertEquals(true, structured.get("found"));
        assertEquals(false, structured.get("ambiguous"));
        assertEquals("Sample", structured.get("className"));
        assertEquals("run", structured.get("methodName"));
        List<?> methodCalls = (List<?>) structured.get("methodCalls");
        assertEquals(1, methodCalls.size());
        assertEquals("execute", ((Map<?, ?>) methodCalls.get(0)).get("methodName"));
    }

    @Test
    void returnsFileAbsenceAsNormalToolResult() {
        McpSchema.CallToolResult result = tool().execute(Map.of(
                "fileName", "Missing.java",
                "methodName", "run"));

        assertFalse(result.isError());
        Map<?, ?> structured = (Map<?, ?>) result.structuredContent();
        assertEquals(false, structured.get("found"));
        assertEquals(0, structured.get("count"));
    }

    @Test
    void rejectsInvalidMethodNameAsToolError() {
        McpSchema.CallToolResult result = tool().execute(Map.of(
                "fileName", "Sample.java",
                "methodName", "not.a.method"));

        assertTrue(result.isError());
    }

    private InspectMethodTool tool() {
        JavaFileSearchService fileSearchService = new JavaFileSearchService(projectRoot);
        return new InspectMethodTool(new JavaMethodInspectionService(fileSearchService));
    }
}
