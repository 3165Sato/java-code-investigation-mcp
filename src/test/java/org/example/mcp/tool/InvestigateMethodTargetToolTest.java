package org.example.mcp.tool;

import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.service.JavaFileSearchService;
import org.example.mcp.service.JavaMethodInspectionService;
import org.example.mcp.service.MethodTargetInvestigationService;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvestigateMethodTargetToolTest {

    @TempDir
    Path projectRoot;

    @Test
    void returnsNestedStructuredResult() throws IOException {
        writeJavaFile("src/Sample.java", """
                class Sample {
                    Entity run() { String sql = selectBySql("STATUS").trim(); return new Entity(); }
                    void updateStatus(String status) {}
                    String selectBySql(String sql) { return sql; }
                }
                """);
        writeJavaFile("src/Entity.java", """
                class Entity {
                    String status;
                    String getStatus() { return status; }
                    void setStatus(String status) { this.status = status; }
                }
                """);

        McpSchema.CallToolResult result = tool().execute(Map.of(
                "fileName", "Sample.java", "methodName", "run", "target", "status"));

        assertFalse(result.isError());
        Map<?, ?> structured = (Map<?, ?>) result.structuredContent();
        assertEquals(true, structured.get("completed"));
        assertNull(structured.get("stoppedAt"));
        Map<?, ?> file = (Map<?, ?>) structured.get("file");
        assertEquals(true, file.get("found"));
        assertEquals("src/Sample.java", file.get("relativePath"));
        Map<?, ?> method = (Map<?, ?>) structured.get("method");
        assertEquals(true, method.get("found"));
        assertEquals("Sample", method.get("className"));
        assertTrue(((String) method.get("source")).contains("selectBySql(\"STATUS\").trim()"));
        List<?> methodCalls = (List<?>) method.get("methodCalls");
        assertEquals(List.of("selectBySql", "trim"), methodCalls.stream()
                .map(Map.class::cast)
                .map(call -> call.get("methodName"))
                .map(Object::toString)
                .sorted()
                .toList());
        Map<?, ?> target = (Map<?, ?>) structured.get("target");
        assertEquals(true, target.get("found"));
        List<?> inStartMethod = (List<?>) target.get("inStartMethod");
        assertEquals(1, inStartMethod.size());
        Map<?, ?> usage = (Map<?, ?>) inStartMethod.get(0);
        assertEquals("STRING_LITERAL", usage.get("usageType"));
        assertEquals("CASE_INSENSITIVE_EXACT", usage.get("matchType"));
        assertEquals("STATUS", usage.get("matchedText"));
        List<?> sameFile = (List<?>) target.get("outsideStartMethodSameFile");
        assertTrue(sameFile.stream().map(Map.class::cast).anyMatch(match ->
                "updateStatus".equals(match.get("methodName"))));
        assertEquals(List.of("Entity", "String"), target.get("referencedTypes"));
        List<?> referencedTypeUsages = (List<?>) target.get("outsideStartMethodReferencedTypes");
        assertTrue(referencedTypeUsages.stream().map(Map.class::cast).anyMatch(match ->
                "Entity".equals(match.get("className"))
                        && "FIELD".equals(match.get("usageType"))
                        && "status".equals(match.get("matchedText"))));
        assertTrue(referencedTypeUsages.stream().map(Map.class::cast).anyMatch(match ->
                "getStatus".equals(match.get("methodName"))
                        && "METHOD_NAME".equals(match.get("usageType"))
                        && "getStatus".equals(match.get("matchedText"))));
        assertTrue(referencedTypeUsages.stream().map(Map.class::cast).anyMatch(match ->
                "setStatus".equals(match.get("methodName"))
                        && "METHOD_NAME".equals(match.get("usageType"))
                        && "setStatus".equals(match.get("matchedText"))));
        assertEquals(0, target.get("outsideStartMethodOtherCount"));
        assertFalse(target.containsKey("outsideStartMethod"));
        assertEquals((Integer) target.get("count"),
                inStartMethod.size() + sameFile.size() + referencedTypeUsages.size()
                        + (Integer) target.get("outsideStartMethodOtherCount"));

        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertTrue(text.contains("method.source="));
        assertTrue(text.contains("selectBySql(\"STATUS\").trim()"));
        assertTrue(text.contains("method.methodCalls:"));
        assertTrue(text.contains("methodName=selectBySql"));
        assertTrue(text.contains("usageType=STRING_LITERAL"));
        assertTrue(text.contains("matchType=CASE_INSENSITIVE_EXACT"));
        assertTrue(text.contains("matchedText=STATUS"));
        assertTrue(text.contains("target.outsideStartMethodSameFile:"));
        assertTrue(text.contains("methodName=updateStatus"));
        assertTrue(text.contains("target.referencedTypes=[Entity, String]"));
        assertTrue(text.contains("target.outsideStartMethodReferencedTypes:"));
        assertTrue(text.contains("className=Entity"));
        assertTrue(text.contains("usageType=FIELD"));
        assertTrue(text.contains("matchedText=getStatus"));
        assertTrue(text.contains("matchedText=setStatus"));
        assertTrue(text.contains("target.outsideStartMethodOtherCount=0"));
    }

    @Test
    void returnsStructuredPartialResultWhenMethodIsAmbiguous() throws IOException {
        writeJavaFile("src/Sample.java", """
                class Sample {
                    void run() {}
                    void run(String value) {}
                }
                """);

        McpSchema.CallToolResult result = tool().execute(Map.of(
                "fileName", "Sample.java", "methodName", "run", "target", "status"));

        assertFalse(result.isError());
        Map<?, ?> structured = (Map<?, ?>) result.structuredContent();
        assertEquals(false, structured.get("completed"));
        assertEquals("METHOD", structured.get("stoppedAt"));
        Map<?, ?> method = (Map<?, ?>) structured.get("method");
        assertEquals(true, method.get("ambiguous"));
        assertEquals(2, method.get("count"));
        Map<?, ?> target = (Map<?, ?>) structured.get("target");
        assertEquals(false, target.get("executed"));
    }

    @Test
    void rejectsMissingRequiredInput() {
        McpSchema.CallToolResult result = tool().execute(Map.of(
                "fileName", "Sample.java", "methodName", "run"));

        assertTrue(result.isError());
    }

    private InvestigateMethodTargetTool tool() {
        JavaFileSearchService fileSearchService = new JavaFileSearchService(projectRoot);
        return new InvestigateMethodTargetTool(new MethodTargetInvestigationService(
                fileSearchService,
                new JavaMethodInspectionService(fileSearchService),
                new TargetUsageSearchService(fileSearchService)));
    }

    private void writeJavaFile(String relativePath, String source) throws IOException {
        Path file = projectRoot.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, source, StandardCharsets.UTF_8);
    }
}
