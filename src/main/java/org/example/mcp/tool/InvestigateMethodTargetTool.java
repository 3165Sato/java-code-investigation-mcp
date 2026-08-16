package org.example.mcp.tool;

import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.service.JavaMethodInspectionService;
import org.example.mcp.service.MethodTargetInvestigationService;
import org.example.mcp.service.TargetUsageSearchService;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** MCP adapter for deterministic orchestration of method and target investigation services. */
public final class InvestigateMethodTargetTool {

    public static final String NAME = "investigate_method_target";

    private final MethodTargetInvestigationService investigationService;

    public InvestigateMethodTargetTool(MethodTargetInvestigationService investigationService) {
        this.investigationService = Objects.requireNonNull(
                investigationService, "investigationService must not be null");
    }

    public McpServerFeatures.SyncToolSpecification specification() {
        McpSchema.Tool tool = McpSchema.Tool.builder(NAME, inputSchema())
                .description("Returns a self-contained Java investigation evidence package: starting-file "
                        + "existence and relative path; the starting method's full source, signature, range, "
                        + "and directly written method calls; syntactically referenced types from its return, "
                        + "parameter, local-variable, generic, and class-literal types; and syntactic target-usage "
                        + "details grouped into the starting method, elsewhere in the same file, referenced-type "
                        + "classes, and a count for all other usages. "
                        + "The structural grouping makes no impact judgment.")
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
        Object rawTarget = arguments == null ? null : arguments.get("target");
        if (!(rawFileName instanceof String fileName)) {
            return error("fileName is required and must be a string");
        }
        if (!(rawMethodName instanceof String methodName)) {
            return error("methodName is required and must be a string");
        }
        if (!(rawTarget instanceof String target)) {
            return error("target is required and must be a string");
        }

        try {
            MethodTargetInvestigationService.InvestigationResult result =
                    investigationService.investigate(fileName, methodName, target);
            return McpSchema.CallToolResult.builder(
                            List.of(McpSchema.TextContent.builder(asText(result)).build()))
                    .structuredContent(asStructuredContent(result))
                    .isError(false)
                    .build();
        } catch (IllegalArgumentException exception) {
            return error(exception.getMessage());
        } catch (IOException exception) {
            return error("Unable to investigate Java method target: " + exception.getMessage());
        }
    }

    private static Map<String, Object> asStructuredContent(
            MethodTargetInvestigationService.InvestigationResult result) {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("completed", result.completed());
        structured.put("stoppedAt", result.stoppedAt() == null ? null : result.stoppedAt().name());
        structured.put("reason", result.reason());
        structured.put("file", fileContent(result.file()));
        structured.put("method", methodContent(result.method()));
        structured.put("target", targetContent(result.target()));
        return structured;
    }

    private static Map<String, Object> fileContent(MethodTargetInvestigationService.FileStage file) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("executed", file.executed());
        content.put("found", file.found());
        content.put("ambiguous", file.ambiguous());
        content.put("count", file.count());
        content.put("relativePath", file.relativePath());
        content.put("candidates", file.candidates());
        return content;
    }

    private static Map<String, Object> methodContent(MethodTargetInvestigationService.MethodStage method) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("executed", method.executed());
        content.put("found", method.found());
        content.put("ambiguous", method.ambiguous());
        content.put("className", method.className());
        content.put("methodName", method.methodName());
        content.put("signature", method.signature());
        content.put("startLine", method.startLine());
        content.put("endLine", method.endLine());
        content.put("source", method.source());
        content.put("methodCalls", method.methodCalls().stream()
                .map(InvestigateMethodTargetTool::methodCallContent)
                .toList());
        content.put("count", method.count());
        content.put("candidates", method.candidates());
        return content;
    }

    private static Map<String, Object> methodCallContent(JavaMethodInspectionService.MethodCall call) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("methodName", call.methodName());
        content.put("scope", call.scope());
        content.put("line", call.line());
        return content;
    }

    private static Map<String, Object> targetContent(MethodTargetInvestigationService.TargetStage target) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("executed", target.executed());
        content.put("target", target.target());
        content.put("found", target.found());
        content.put("count", target.count());
        content.put("inStartMethod", target.inStartMethod().stream()
                .map(InvestigateMethodTargetTool::usageContent)
                .toList());
        content.put("outsideStartMethodSameFile", target.outsideStartMethodSameFile().stream()
                .map(InvestigateMethodTargetTool::usageContent)
                .toList());
        content.put("referencedTypes", target.referencedTypes());
        content.put("outsideStartMethodReferencedTypes", target.outsideStartMethodReferencedTypes().stream()
                .map(InvestigateMethodTargetTool::usageContent)
                .toList());
        content.put("outsideStartMethodOtherCount", target.outsideStartMethodOtherCount());
        return content;
    }

    private static Map<String, Object> usageContent(TargetUsageSearchService.UsageMatch match) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("fileName", match.fileName());
        content.put("relativePath", match.relativePath());
        content.put("className", match.className());
        content.put("methodName", match.methodName());
        content.put("line", match.line());
        content.put("usageType", match.usageType().name());
        content.put("matchType", match.matchType().name());
        content.put("matchedText", match.matchedText());
        return content;
    }

    private static String asText(MethodTargetInvestigationService.InvestigationResult result) {
        StringBuilder output = new StringBuilder()
                .append("completed=").append(result.completed()).append(System.lineSeparator())
                .append("file.found=").append(result.file().found()).append(System.lineSeparator())
                .append("file.relativePath=").append(result.file().relativePath()).append(System.lineSeparator())
                .append("method.found=").append(result.method().found()).append(System.lineSeparator())
                .append("method.ambiguous=").append(result.method().ambiguous()).append(System.lineSeparator())
                .append("method.className=").append(result.method().className()).append(System.lineSeparator())
                .append("method.methodName=").append(result.method().methodName()).append(System.lineSeparator())
                .append("method.signature=").append(result.method().signature()).append(System.lineSeparator())
                .append("method.startLine=").append(result.method().startLine()).append(System.lineSeparator())
                .append("method.endLine=").append(result.method().endLine()).append(System.lineSeparator())
                .append("method.source=").append(System.lineSeparator())
                .append(result.method().source()).append(System.lineSeparator())
                .append("method.methodCalls:").append(System.lineSeparator());
        appendMethodCalls(output, result.method().methodCalls());
        output.append("target.target=").append(result.target().target()).append(System.lineSeparator())
                .append("target.executed=").append(result.target().executed()).append(System.lineSeparator())
                .append("target.found=").append(result.target().found()).append(System.lineSeparator())
                .append("target.count=").append(result.target().count()).append(System.lineSeparator())
                .append("target.inStartMethod:").append(System.lineSeparator());
        appendUsages(output, result.target().inStartMethod());
        output.append("target.outsideStartMethodSameFile:").append(System.lineSeparator());
        appendUsages(output, result.target().outsideStartMethodSameFile());
        output.append("target.referencedTypes=")
                .append(result.target().referencedTypes())
                .append(System.lineSeparator())
                .append("target.outsideStartMethodReferencedTypes:")
                .append(System.lineSeparator());
        appendUsages(output, result.target().outsideStartMethodReferencedTypes());
        output.append("target.outsideStartMethodOtherCount=")
                .append(result.target().outsideStartMethodOtherCount());
        if (!result.completed()) {
            output.append(System.lineSeparator())
                    .append("stoppedAt=").append(result.stoppedAt())
                    .append(System.lineSeparator())
                    .append("reason=").append(result.reason());
        }
        return output.toString();
    }

    private static void appendMethodCalls(
            StringBuilder output,
            List<JavaMethodInspectionService.MethodCall> methodCalls) {
        for (JavaMethodInspectionService.MethodCall call : methodCalls) {
            output.append("- methodName=").append(call.methodName())
                    .append(", scope=").append(call.scope())
                    .append(", line=").append(call.line())
                    .append(System.lineSeparator());
        }
    }

    private static void appendUsages(
            StringBuilder output,
            List<TargetUsageSearchService.UsageMatch> usages) {
        for (TargetUsageSearchService.UsageMatch usage : usages) {
            output.append("- fileName=").append(usage.fileName())
                    .append(", relativePath=").append(usage.relativePath())
                    .append(", className=").append(usage.className())
                    .append(", methodName=").append(usage.methodName())
                    .append(", line=").append(usage.line())
                    .append(", usageType=").append(usage.usageType().name())
                    .append(", matchType=").append(usage.matchType().name())
                    .append(", matchedText=").append(usage.matchedText())
                    .append(System.lineSeparator());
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

        Map<String, Object> methodNameSchema = new LinkedHashMap<>();
        methodNameSchema.put("type", "string");
        methodNameSchema.put("minLength", 1);
        methodNameSchema.put("description", "Java method name, for example findById");

        Map<String, Object> targetSchema = new LinkedHashMap<>();
        targetSchema.put("type", "string");
        targetSchema.put("minLength", 1);
        targetSchema.put("description", "Target text to match in supported Java AST nodes, for example status");

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("fileName", fileNameSchema);
        properties.put("methodName", methodNameSchema);
        properties.put("target", targetSchema);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.of("fileName", "methodName", "target"));
        schema.put("additionalProperties", false);
        return schema;
    }
}
