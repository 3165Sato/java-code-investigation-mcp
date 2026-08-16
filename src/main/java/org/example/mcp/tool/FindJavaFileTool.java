package org.example.mcp.tool;

import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.service.JavaFileSearchService;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** MCP adapter for the deterministic Java filename search service. */
public final class FindJavaFileTool {
    public static final String NAME = "find_java_file";
    private final JavaFileSearchService searchService;

    public FindJavaFileTool(JavaFileSearchService searchService) {
        this.searchService = Objects.requireNonNull(searchService, "searchService must not be null");
    }

    public McpServerFeatures.SyncToolSpecification specification() {
        McpSchema.Tool tool = McpSchema.Tool.builder(NAME, inputSchema())
                .description("Find every exact filename match for a bare .java filename under JAVA_PROJECT_ROOT. "
                        + "Returns sorted project-relative paths and never modifies the project.")
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(true)
                        .destructiveHint(false)
                        .idempotentHint(true)
                        .openWorldHint(false)
                        .build())
                .build();
        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> execute(request.arguments()))
                .build();
    }

    McpSchema.CallToolResult execute(Map<String, Object> arguments) {
        Object rawFileName = arguments == null ? null : arguments.get("fileName");
        if (!(rawFileName instanceof String fileName)) {
            return error("fileName is required and must be a string");
        }
        try {
            JavaFileSearchService.SearchResult result = searchService.findJavaFile(fileName);
            Map<String, Object> structured = new LinkedHashMap<>();
            structured.put("fileName", result.fileName());
            structured.put("found", result.found());
            structured.put("count", result.count());
            structured.put("matches", result.matches());
            return McpSchema.CallToolResult.builder(
                            List.of(McpSchema.TextContent.builder(result.asText()).build()))
                    .structuredContent(structured)
                    .isError(false)
                    .build();
        } catch (IllegalArgumentException exception) {
            return error(exception.getMessage());
        } catch (IOException exception) {
            return error("Unable to search JAVA_PROJECT_ROOT: " + exception.getMessage());
        }
    }

    private static McpSchema.CallToolResult error(String message) {
        return McpSchema.CallToolResult.builder(
                        List.of(McpSchema.TextContent.builder("Error: " + message).build()))
                .isError(true)
                .build();
    }

    private static Map<String, Object> inputSchema() {
        Map<String, Object> fileNameSchema = new LinkedHashMap<>();
        fileNameSchema.put("type", "string");
        fileNameSchema.put("minLength", 6);
        fileNameSchema.put("pattern", "^[^/\\\\:]+\\.java$");
        fileNameSchema.put("description", "Bare Java source filename, for example DbInvoiceService.java");
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("fileName", fileNameSchema);
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.of("fileName"));
        schema.put("additionalProperties", false);
        return schema;
    }
}
