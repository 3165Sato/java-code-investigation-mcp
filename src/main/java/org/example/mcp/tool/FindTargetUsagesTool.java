package org.example.mcp.tool;

import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.service.TargetUsageSearchService;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** MCP adapter for deterministic syntactic target usage searches. */
public final class FindTargetUsagesTool {

    public static final String NAME = "find_target_usages";

    private final TargetUsageSearchService usageSearchService;

    public FindTargetUsagesTool(TargetUsageSearchService usageSearchService) {
        this.usageSearchService = Objects.requireNonNull(usageSearchService, "usageSearchService must not be null");
    }

    public McpServerFeatures.SyncToolSpecification specification() {
        McpSchema.Tool tool = McpSchema.Tool.builder(NAME, inputSchema())
                .description("Find deterministic syntactic occurrences of a target in JavaParser AST nodes. "
                        + "Classifies declarations, method names, and string literals without symbol resolution.")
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
        Object rawTarget = arguments == null ? null : arguments.get("target");
        if (!(rawTarget instanceof String target)) {
            return error("target is required and must be a string");
        }

        try {
            TargetUsageSearchService.UsageSearchResult result = usageSearchService.findTargetUsages(target);
            return McpSchema.CallToolResult.builder(
                            List.of(McpSchema.TextContent.builder(asText(result)).build()))
                    .structuredContent(asStructuredContent(result))
                    .isError(false)
                    .build();
        } catch (IllegalArgumentException exception) {
            return error(exception.getMessage());
        } catch (IOException exception) {
            return error("Unable to search Java target usages: " + exception.getMessage());
        }
    }

    private static Map<String, Object> asStructuredContent(TargetUsageSearchService.UsageSearchResult result) {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("target", result.target());
        structured.put("found", result.found());
        structured.put("count", result.count());
        structured.put("matches", result.matches().stream().map(match -> {
            Map<String, Object> usage = new LinkedHashMap<>();
            usage.put("fileName", match.fileName());
            usage.put("relativePath", match.relativePath());
            usage.put("className", match.className());
            usage.put("methodName", match.methodName());
            usage.put("line", match.line());
            usage.put("usageType", match.usageType().name());
            usage.put("matchType", match.matchType().name());
            usage.put("matchedText", match.matchedText());
            return usage;
        }).toList());
        return structured;
    }

    private static String asText(TargetUsageSearchService.UsageSearchResult result) {
        StringBuilder output = new StringBuilder()
                .append("target=").append(result.target()).append(System.lineSeparator())
                .append("found=").append(result.found()).append(System.lineSeparator())
                .append("count=").append(result.count()).append(System.lineSeparator())
                .append("matches:");
        for (TargetUsageSearchService.UsageMatch match : result.matches()) {
            output.append(System.lineSeparator())
                    .append("- ").append(match.relativePath()).append(':').append(match.line())
                    .append(" usageType=").append(match.usageType())
                    .append(" matchType=").append(match.matchType())
                    .append(" matchedText=").append(match.matchedText())
                    .append(" className=").append(match.className())
                    .append(" methodName=").append(match.methodName());
        }
        return output.toString();
    }

    private static McpSchema.CallToolResult error(String message) {
        return McpSchema.CallToolResult.builder(
                        List.of(McpSchema.TextContent.builder("Error: " + message).build()))
                .isError(true)
                .build();
    }

    private static Map<String, Object> inputSchema() {
        Map<String, Object> targetSchema = new LinkedHashMap<>();
        targetSchema.put("type", "string");
        targetSchema.put("minLength", 1);
        targetSchema.put("description", "Target text to match in supported Java AST nodes, for example status");

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("target", targetSchema);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.of("target"));
        schema.put("additionalProperties", false);
        return schema;
    }
}
