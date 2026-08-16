package org.example.mcp;

import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.service.JavaFileSearchService;
import org.example.mcp.service.JavaMethodInspectionService;
import org.example.mcp.service.MethodTargetInvestigationService;
import org.example.mcp.service.TargetUsageSearchService;
import org.example.mcp.tool.FindJavaFileTool;
import org.example.mcp.tool.FindTargetUsagesTool;
import org.example.mcp.tool.InspectMethodTool;
import org.example.mcp.tool.InvestigateMethodTargetTool;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaCodeInvestigationMcpServerTest {
    @TempDir
    Path projectRoot;

    @Test
    void requiresJavaProjectRoot() {
        IllegalArgumentException missing = assertThrows(
                IllegalArgumentException.class,
                () -> JavaCodeInvestigationMcpServer.createSearchService(null));
        IllegalArgumentException blank = assertThrows(
                IllegalArgumentException.class,
                () -> JavaCodeInvestigationMcpServer.createSearchService("  "));
        assertEquals("JAVA_PROJECT_ROOT environment variable is not set", missing.getMessage());
        assertEquals("JAVA_PROJECT_ROOT environment variable is not set", blank.getMessage());
    }

    @Test
    void rejectsMissingJavaProjectRootDirectory() {
        Path missing = projectRoot.resolve("missing");
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JavaCodeInvestigationMcpServer.createSearchService(missing.toString()));
        assertEquals("JAVA_PROJECT_ROOT does not exist: " + missing.toAbsolutePath().normalize(),
                exception.getMessage());
    }

    @Test
    void defaultsToHarnessProfileWhenUnspecified() {
        assertEquals(JavaCodeInvestigationMcpServer.ToolProfile.HARNESS,
                JavaCodeInvestigationMcpServer.resolveToolProfile(null));
        assertEquals(JavaCodeInvestigationMcpServer.ToolProfile.HARNESS,
                JavaCodeInvestigationMcpServer.resolveToolProfile("  "));
        assertEquals(List.of("investigate_method_target"), exposedToolNames(null));
    }

    @Test
    void harnessProfileExposesOnlyInvestigationTool() {
        assertEquals(List.of("investigate_method_target"), exposedToolNames("HaRnEsS"));
        String description = exposedToolSpecifications("harness").get(0).tool().description();
        assertTrue(description.contains("full source"));
        assertTrue(description.contains("directly written method calls"));
        assertTrue(description.contains("elsewhere in the same file"));
        assertTrue(description.contains("syntactically referenced types"));
        assertTrue(description.contains("referenced-type classes"));
    }

    @Test
    void debugProfileExposesAllFourTools() {
        assertEquals(List.of(
                        "find_java_file",
                        "inspect_method",
                        "find_target_usages",
                        "investigate_method_target"),
                exposedToolNames("DEBUG"));
    }

    @Test
    void unknownProfileFallsBackToHarness() {
        assertEquals(JavaCodeInvestigationMcpServer.ToolProfile.HARNESS,
                JavaCodeInvestigationMcpServer.resolveToolProfile("unknown"));
        assertEquals(List.of("investigate_method_target"), exposedToolNames("unknown"));
    }

    @Test
    void harnessProfileExecutesInvestigationThroughExistingServices() throws IOException {
        Path source = projectRoot.resolve("src/DbInvoiceService.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, """
                class DbInvoiceService {
                    Object findById() { return "STATUS"; }
                }
                """, StandardCharsets.UTF_8);

        List<McpServerFeatures.SyncToolSpecification> specifications = exposedToolSpecifications("harness");
        McpSchema.CallToolResult callResult = specifications.get(0).callHandler().apply(
                null,
                McpSchema.CallToolRequest.builder("investigate_method_target")
                        .arguments(Map.of(
                                "fileName", "DbInvoiceService.java",
                                "methodName", "findById",
                                "target", "status"))
                        .build());

        assertFalse(callResult.isError());
        Map<?, ?> structured = (Map<?, ?>) callResult.structuredContent();
        assertEquals(true, ((Map<?, ?>) structured.get("file")).get("found"));
        assertEquals(true, ((Map<?, ?>) structured.get("method")).get("found"));
        List<?> inStartMethod = (List<?>) ((Map<?, ?>) structured.get("target")).get("inStartMethod");
        assertTrue(inStartMethod.stream().map(Map.class::cast).anyMatch(usage ->
                usage.get("className").equals("DbInvoiceService")
                        && usage.get("methodName").equals("findById")
                        && usage.get("usageType").equals("STRING_LITERAL")
                        && usage.get("matchedText").equals("STATUS")));
    }

    @Test
    void debugProfileKeepsPrimitiveToolHandlersCallable() throws IOException {
        Path source = projectRoot.resolve("src/Sample.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Sample { void run() { String value = \"STATUS\"; } }",
                StandardCharsets.UTF_8);

        List<McpServerFeatures.SyncToolSpecification> specifications = exposedToolSpecifications("debug");
        Map<String, Map<String, Object>> argumentsByTool = Map.of(
                "find_java_file", Map.of("fileName", "Sample.java"),
                "inspect_method", Map.of("fileName", "Sample.java", "methodName", "run"),
                "find_target_usages", Map.of("target", "status"));

        for (McpServerFeatures.SyncToolSpecification specification : specifications.subList(0, 3)) {
            McpSchema.CallToolResult callResult = specification.callHandler().apply(
                    null,
                    McpSchema.CallToolRequest.builder(specification.tool().name())
                            .arguments(argumentsByTool.get(specification.tool().name()))
                            .build());
            assertFalse(callResult.isError(), specification.tool().name());
        }
    }

    private List<String> exposedToolNames(String configuredProfile) {
        return exposedToolSpecifications(configuredProfile).stream()
                .map(specification -> specification.tool().name())
                .toList();
    }

    private List<McpServerFeatures.SyncToolSpecification> exposedToolSpecifications(String configuredProfile) {
        JavaFileSearchService fileSearchService = new JavaFileSearchService(projectRoot);
        JavaMethodInspectionService methodInspectionService =
                new JavaMethodInspectionService(fileSearchService);
        TargetUsageSearchService targetUsageSearchService =
                new TargetUsageSearchService(fileSearchService);
        return JavaCodeInvestigationMcpServer.exposedToolSpecifications(
                        JavaCodeInvestigationMcpServer.resolveToolProfile(configuredProfile),
                        new FindJavaFileTool(fileSearchService).specification(),
                        new InspectMethodTool(methodInspectionService).specification(),
                        new FindTargetUsagesTool(targetUsageSearchService).specification(),
                        new InvestigateMethodTargetTool(new MethodTargetInvestigationService(
                                fileSearchService,
                                methodInspectionService,
                                targetUsageSearchService)).specification());
    }
}
