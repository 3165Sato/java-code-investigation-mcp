# Java Code Investigation MCP

A minimal, read-only STDIO MCP server that deterministically finds Java source files beneath a configured project root.

## Build

Java 17 or later is required. The Maven Wrapper avoids a global Maven dependency.

```powershell
.\mvnw.cmd clean package
```

## Run

```powershell
$env:JAVA_PROJECT_ROOT="C:\Workspace\SAStruts_S2JDBC_project"
$env:JAVA_MCP_TOOL_PROFILE="harness"
java -jar target\java-code-investigation-mcp-0.1.0.jar
```

The process communicates only through MCP JSON-RPC on standard input/output. Startup errors are written to standard error.

## Tool exposure profiles

`JAVA_MCP_TOOL_PROFILE` controls which tools MCP clients receive from `tools/list`. Values are case-insensitive.

For normal use, select the default `harness` profile:

```powershell
$env:JAVA_MCP_TOOL_PROFILE="harness"
```

This profile exposes only `investigate_method_target`. The primitive tools do not appear in MCP clients' `tools/list`, while their underlying services remain available to the harness tool.

For development and debugging, select the `debug` profile:

```powershell
$env:JAVA_MCP_TOOL_PROFILE="debug"
```

This profile exposes `find_java_file`, `inspect_method`, `find_target_usages`, and `investigate_method_target`.

If `JAVA_MCP_TOOL_PROFILE` is unset, blank, or has an unknown value, the server safely falls back to `harness`.

## Tools

`find_java_file` accepts a bare Java filename such as `DbInvoiceService.java`. Paths, path traversal, empty names, and names without the `.java` suffix are rejected. Matches are exact, sorted paths relative to `JAVA_PROJECT_ROOT`.

The search skips `.git`, `.idea`, `.vscode`, `target`, `build`, `.gradle`, and `node_modules` directories and does not follow symbolic links.

`inspect_method` accepts a bare Java filename and method name. It uses the JavaParser AST to return the enclosing class, declaration signature, source range, source text, and directly written method calls. It does not resolve symbols or infer receiver types. Overloaded method names are returned as ambiguous candidates rather than selecting one.

`find_target_usages` accepts a target string and searches JavaParser AST nodes in every non-excluded Java source. It classifies field, parameter, local-variable, method-name, and string-literal occurrences and reports exact, case-insensitive exact, or containing matches. Comments and JavaDoc are not searched.

`investigate_method_target` accepts a Java filename, starting method name, and target string. It returns a self-contained evidence package containing file existence and relative path, the full starting-method source and directly written method calls, simple type names written syntactically in its return type, parameters, local variables, generic arguments, and class literals, detailed target usages in the starting method, detailed usages elsewhere in the same file, detailed usages belonging to those directly referenced type names, and a count of all remaining usages. Type names are not resolved through imports or symbols. Missing or ambiguous starting files and methods stop later stages and return a structured reason; the grouping is syntactic and structural, not an impact assessment.
