package org.example.mcp;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import org.example.mcp.service.JavaFileSearchService;
import org.example.mcp.service.JavaMethodInspectionService;
import org.example.mcp.service.MethodTargetInvestigationService;
import org.example.mcp.service.TargetUsageSearchService;
import org.example.mcp.tool.FindTargetUsagesTool;
import org.example.mcp.tool.FindJavaFileTool;
import org.example.mcp.tool.InvestigateMethodTargetTool;
import org.example.mcp.tool.InspectMethodTool;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Entry point for the java-code-investigation STDIO MCP server. */
public final class JavaCodeInvestigationMcpServer {
    private static final String PROJECT_ROOT_ENV = "JAVA_PROJECT_ROOT";
    private static final String TOOL_PROFILE_ENV = "JAVA_MCP_TOOL_PROFILE";
    private static final String SERVER_NAME = "java-code-investigation";
    private static final String SERVER_VERSION = "0.1.0";

    private JavaCodeInvestigationMcpServer() {
    }

    public static void main(String[] args) {
        try {
            ToolProfile toolProfile = resolveToolProfile(System.getenv(TOOL_PROFILE_ENV));
            JavaFileSearchService searchService = createSearchService(System.getenv(PROJECT_ROOT_ENV));
            JavaMethodInspectionService methodInspectionService = new JavaMethodInspectionService(searchService);
            TargetUsageSearchService targetUsageSearchService = new TargetUsageSearchService(searchService);
            FindJavaFileTool findJavaFileTool = new FindJavaFileTool(searchService);
            InspectMethodTool inspectMethodTool = new InspectMethodTool(methodInspectionService);
            FindTargetUsagesTool findTargetUsagesTool = new FindTargetUsagesTool(targetUsageSearchService);
            InvestigateMethodTargetTool investigateMethodTargetTool = new InvestigateMethodTargetTool(
                    new MethodTargetInvestigationService(
                            searchService, methodInspectionService, targetUsageSearchService));
            StdioServerTransportProvider transport =
                    new StdioServerTransportProvider(McpJsonDefaults.getMapper());
            McpSyncServer server = McpServer.sync(transport)
                    .serverInfo(SERVER_NAME, SERVER_VERSION)
                    .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
                    .tools(exposedToolSpecifications(
                            toolProfile,
                            findJavaFileTool.specification(),
                            inspectMethodTool.specification(),
                            findTargetUsagesTool.specification(),
                            investigateMethodTargetTool.specification()))
                    .build();
            Runtime.getRuntime().addShutdownHook(new Thread(server::close, "mcp-shutdown"));
        } catch (Exception exception) {
            System.err.println("Failed to start " + SERVER_NAME + ": " + exception.getMessage());
            System.exit(1);
        }
    }

    static JavaFileSearchService createSearchService(String configuredRoot) {
        if (configuredRoot == null || configuredRoot.isBlank()) {
            throw new IllegalArgumentException(PROJECT_ROOT_ENV + " environment variable is not set");
        }
        try {
            return new JavaFileSearchService(Path.of(configuredRoot));
        } catch (InvalidPathException exception) {
            throw new IllegalArgumentException(PROJECT_ROOT_ENV + " is not a valid path: " + configuredRoot, exception);
        }
    }

    static ToolProfile resolveToolProfile(String configuredProfile) {
        if (configuredProfile == null || configuredProfile.isBlank()) {
            return ToolProfile.HARNESS;
        }
        return switch (configuredProfile.trim().toLowerCase(Locale.ROOT)) {
            case "debug" -> ToolProfile.DEBUG;
            case "harness" -> ToolProfile.HARNESS;
            default -> ToolProfile.HARNESS;
        };
    }

    static List<McpServerFeatures.SyncToolSpecification> exposedToolSpecifications(
            ToolProfile profile,
            McpServerFeatures.SyncToolSpecification findJavaFile,
            McpServerFeatures.SyncToolSpecification inspectMethod,
            McpServerFeatures.SyncToolSpecification findTargetUsages,
            McpServerFeatures.SyncToolSpecification investigateMethodTarget) {
        if (profile == ToolProfile.DEBUG) {
            return List.of(findJavaFile, inspectMethod, findTargetUsages, investigateMethodTarget);
        }
        return List.of(investigateMethodTarget);
    }

    enum ToolProfile {
        HARNESS,
        DEBUG
    }
}
