package org.example.mcp.service;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Position;
import com.github.javaparser.Range;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.ClassExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;

import javax.lang.model.SourceVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Locates and inspects method declarations using a JavaParser AST without symbol resolution. */
public final class JavaMethodInspectionService {

    private final JavaFileSearchService fileSearchService;
    private final JavaParser parser;

    public JavaMethodInspectionService(JavaFileSearchService fileSearchService) {
        this.fileSearchService = Objects.requireNonNull(fileSearchService, "fileSearchService must not be null");
        ParserConfiguration configuration = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_8)
                .setCharacterEncoding(StandardCharsets.UTF_8)
                .setStoreTokens(true);
        this.parser = new JavaParser(configuration);
    }

    public InspectionResult inspectMethod(String fileName, String methodName) throws IOException {
        JavaFileSearchService.validateFileName(fileName);
        validateMethodName(methodName);

        JavaFileSearchService.SearchResult fileSearch = fileSearchService.findJavaFile(fileName);
        if (!fileSearch.found()) {
            return InspectionResult.notFound(fileName, methodName);
        }
        if (fileSearch.count() > 1) {
            return InspectionResult.ambiguous(fileName, methodName, fileSearch.matches());
        }

        Path javaFile = fileSearchService.projectRoot().resolve(fileSearch.matches().get(0)).normalize();
        CompilationUnit compilationUnit = parse(javaFile);
        List<MethodDeclaration> methods = compilationUnit.findAll(MethodDeclaration.class).stream()
                .filter(method -> method.getNameAsString().equals(methodName))
                .sorted(Comparator.comparing(method -> method.getBegin().orElse(Position.HOME)))
                .toList();

        if (methods.isEmpty()) {
            return InspectionResult.notFound(fileName, methodName);
        }
        if (methods.size() > 1) {
            List<String> candidates = methods.stream().map(this::signature).toList();
            return InspectionResult.ambiguous(fileName, methodName, candidates);
        }

        MethodDeclaration method = methods.get(0);
        Range range = method.getRange()
                .orElseThrow(() -> new IOException("JavaParser did not provide a source range for " + methodName));
        String source = method.getTokenRange()
                .map(Object::toString)
                .orElseThrow(() -> new IOException("JavaParser did not provide source tokens for " + methodName));
        List<MethodCall> methodCalls = method.getBody()
                .map(body -> body.findAll(MethodCallExpr.class).stream()
                        .sorted(Comparator.comparing(call -> call.getBegin().orElse(Position.HOME)))
                        .map(this::toMethodCall)
                        .toList())
                .orElseGet(List::of);
        List<String> referencedTypes = referencedTypes(method);

        return InspectionResult.found(
                fileName,
                enclosingTypeName(method),
                methodName,
                signature(method),
                range.begin.line,
                range.end.line,
                source,
                methodCalls,
                referencedTypes);
    }

    public static void validateMethodName(String methodName) {
        if (methodName == null || methodName.isBlank()) {
            throw new IllegalArgumentException("methodName must not be empty");
        }
        if (!SourceVersion.isIdentifier(methodName) || SourceVersion.isKeyword(methodName)) {
            throw new IllegalArgumentException("methodName must be a Java method name");
        }
    }

    private CompilationUnit parse(Path javaFile) throws IOException {
        ParseResult<CompilationUnit> parseResult = parser.parse(javaFile);
        if (!parseResult.isSuccessful() || parseResult.getResult().isEmpty()) {
            String problems = parseResult.getProblems().stream()
                    .map(Object::toString)
                    .sorted()
                    .reduce((left, right) -> left + "; " + right)
                    .orElse("unknown parse error");
            throw new IOException("Unable to parse " + javaFile + ": " + problems);
        }
        return parseResult.getResult().orElseThrow();
    }

    private MethodCall toMethodCall(MethodCallExpr call) {
        return new MethodCall(
                call.getNameAsString(),
                call.getScope().map(Object::toString).orElse(null),
                call.getBegin().map(position -> position.line).orElse(-1));
    }

    private List<String> referencedTypes(MethodDeclaration method) {
        Set<String> referencedTypes = new LinkedHashSet<>();
        addSimpleTypeNames(method.getType(), referencedTypes);
        method.getParameters().forEach(parameter -> addSimpleTypeNames(parameter.getType(), referencedTypes));
        method.getBody().ifPresent(body -> {
            body.findAll(VariableDeclarator.class).stream()
                    .sorted(Comparator.comparing(variable -> variable.getBegin().orElse(Position.HOME)))
                    .forEach(variable -> addSimpleTypeNames(variable.getType(), referencedTypes));
            body.findAll(ClassExpr.class).stream()
                    .sorted(Comparator.comparing(classExpr -> classExpr.getBegin().orElse(Position.HOME)))
                    .forEach(classExpr -> addSimpleTypeNames(classExpr.getType(), referencedTypes));
        });
        return List.copyOf(referencedTypes);
    }

    private void addSimpleTypeNames(Type type, Set<String> referencedTypes) {
        type.findAll(ClassOrInterfaceType.class).stream()
                .filter(candidate -> candidate.getParentNode()
                        .filter(parent -> parent instanceof ClassOrInterfaceType parentType
                                && parentType.getScope().filter(scope -> scope == candidate).isPresent())
                        .isEmpty())
                .forEach(candidate -> referencedTypes.add(candidate.getNameAsString()));
    }

    private String signature(MethodDeclaration method) {
        return method.getDeclarationAsString(true, true, true).trim();
    }

    private String enclosingTypeName(MethodDeclaration method) {
        Node current = method.getParentNode().orElse(null);
        while (current != null) {
            if (current instanceof TypeDeclaration<?> typeDeclaration) {
                return typeDeclaration.getNameAsString();
            }
            current = current.getParentNode().orElse(null);
        }
        return null;
    }

    public record MethodCall(String methodName, String scope, int line) {
    }

    public record InspectionResult(
            boolean found,
            boolean ambiguous,
            String fileName,
            String className,
            String methodName,
            String signature,
            Integer startLine,
            Integer endLine,
            String source,
            List<MethodCall> methodCalls,
            List<String> referencedTypes,
            int count,
            List<String> candidates) {

        public InspectionResult {
            methodCalls = List.copyOf(methodCalls);
            referencedTypes = List.copyOf(referencedTypes);
            candidates = List.copyOf(candidates);
        }

        static InspectionResult found(
                String fileName,
                String className,
                String methodName,
                String signature,
                int startLine,
                int endLine,
                String source,
                List<MethodCall> methodCalls,
                List<String> referencedTypes) {
            return new InspectionResult(
                    true, false, fileName, className, methodName, signature,
                    startLine, endLine, source, methodCalls, referencedTypes, 1, List.of());
        }

        static InspectionResult notFound(String fileName, String methodName) {
            return new InspectionResult(
                    false, false, fileName, null, methodName, null,
                    null, null, null, List.of(), List.of(), 0, List.of());
        }

        static InspectionResult ambiguous(String fileName, String methodName, List<String> candidates) {
            return new InspectionResult(
                    true, true, fileName, null, methodName, null,
                    null, null, null, List.of(), List.of(), candidates.size(), candidates);
        }
    }
}
