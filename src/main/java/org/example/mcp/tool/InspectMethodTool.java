package org.example.mcp.tool;

import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.service.JavaMethodInspectionService;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** MCP adapter for deterministic Java method AST inspection. */
public final class InspectMethodTool {

    public static final String NAME = "inspect_method";

    private final JavaMethodInspectionService inspectionService;

    public InspectMethodTool(JavaMethodInspectionService inspectionService) {
        this.inspectionService = Objects.requireNonNull(inspectionService, "inspectionService must not be null");
    }

    public McpServerFeatures.SyncToolSpecification specification() {
        McpSchema.Tool tool = McpSchema.Tool.builder(NAME, inputSchema())
                .description("Inspect one Java method declaration with JavaParser. Returns its source range, "
                        + "signature, source, and syntactically nested method calls without resolving types.")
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
        Object rawMethodName = arguments == null ? null : arguments.get("methodName");
        if (!(rawFileName instanceof String fileName)) {
            return error("fileName is required and must be a string");
        }
        if (!(rawMethodName instanceof String methodName)) {
            return error("methodName is required and must be a string");
        }

        try {
            JavaMethodInspectionService.InspectionResult result =
                    inspectionService.inspectMethod(fileName, methodName);
            return McpSchema.CallToolResult.builder(
                            List.of(McpSchema.TextContent.builder(asText(result)).build()))
                    .structuredContent(asStructuredContent(result))
                    .isError(false)
                    .build();
        } catch (IllegalArgumentException exception) {
            return error(exception.getMessage());
        } catch (IOException exception) {
            return error("Unable to inspect Java method: " + exception.getMessage());
        }
    }

    private static Map<String, Object> asStructuredContent(
            JavaMethodInspectionService.InspectionResult result) {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("found", result.found());
        structured.put("ambiguous", result.ambiguous());
        structured.put("fileName", result.fileName());
        structured.put("className", result.className());
        structured.put("methodName", result.methodName());
        structured.put("signature", result.signature());
        structured.put("startLine", result.startLine());
        structured.put("endLine", result.endLine());
        structured.put("source", result.source());
        structured.put("methodCalls", result.methodCalls().stream().map(call -> {
            Map<String, Object> methodCall = new LinkedHashMap<>();
            methodCall.put("methodName", call.methodName());
            methodCall.put("scope", call.scope());
            methodCall.put("line", call.line());
            return methodCall;
        }).toList());
        structured.put("count", result.count());
        structured.put("candidates", result.candidates());
        return structured;
    }

    private static String asText(JavaMethodInspectionService.InspectionResult result) {
        StringBuilder output = new StringBuilder()
                .append("fileName=").append(result.fileName()).append(System.lineSeparator())
                .append("found=").append(result.found()).append(System.lineSeparator())
                .append("ambiguous=").append(result.ambiguous()).append(System.lineSeparator())
                .append("count=").append(result.count()).append(System.lineSeparator());

        if (result.ambiguous()) {
            output.append("candidates:");
            for (String candidate : result.candidates()) {
                output.append(System.lineSeparator()).append("- ").append(candidate);
            }
            return output.toString();
        }
        if (!result.found()) {
            return output.append("methodName=").append(result.methodName()).toString();
        }

        output.append("className=").append(result.className()).append(System.lineSeparator())
                .append("methodName=").append(result.methodName()).append(System.lineSeparator())
                .append("signature=").append(result.signature()).append(System.lineSeparator())
                .append("startLine=").append(result.startLine()).append(System.lineSeparator())
                .append("endLine=").append(result.endLine()).append(System.lineSeparator())
                .append("source:").append(System.lineSeparator()).append(result.source())
                .append(System.lineSeparator()).append("methodCalls:");
        for (JavaMethodInspectionService.MethodCall call : result.methodCalls()) {
            output.append(System.lineSeparator())
                    .append("- methodName=").append(call.methodName())
                    .append(", scope=").append(call.scope())
                    .append(", line=").append(call.line());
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
        Map<String, Object> fileNameSchema = new LinkedHashMap<>();
        fileNameSchema.put("type", "string");
        fileNameSchema.put("minLength", 6);
        fileNameSchema.put("pattern", "^[^/\\\\:]+\\.java$");
        fileNameSchema.put("description", "Bare Java source filename, for example DbInvoiceService.java");

        Map<String, Object> methodNameSchema = new LinkedHashMap<>();
        methodNameSchema.put("type", "string");
        methodNameSchema.put("minLength", 1);
        methodNameSchema.put("description", "Java method name, for example findById");

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("fileName", fileNameSchema);
        properties.put("methodName", methodNameSchema);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.of("fileName", "methodName"));
        schema.put("additionalProperties", false);
        return schema;
    }
}
