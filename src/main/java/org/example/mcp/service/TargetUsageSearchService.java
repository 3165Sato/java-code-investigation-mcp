package org.example.mcp.service;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Searches JavaParser AST nodes for deterministic syntactic target occurrences. */
public final class TargetUsageSearchService {

    private static final Set<String> EXCLUDED_DIRECTORIES = Set.of(
            ".git", ".idea", ".vscode", "target", "build", ".gradle", "node_modules");

    private static final Comparator<UsageMatch> MATCH_ORDER = Comparator
            .comparing(UsageMatch::relativePath)
            .thenComparingInt(UsageMatch::line)
            .thenComparing(match -> match.usageType().name())
            .thenComparing(UsageMatch::matchedText)
            .thenComparing(match -> Objects.toString(match.methodName(), ""));

    private final Path projectRoot;
    private final JavaParser parser;

    public TargetUsageSearchService(JavaFileSearchService fileSearchService) {
        Objects.requireNonNull(fileSearchService, "fileSearchService must not be null");
        this.projectRoot = fileSearchService.projectRoot();
        ParserConfiguration configuration = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_8)
                .setCharacterEncoding(StandardCharsets.UTF_8)
                .setStoreTokens(true);
        this.parser = new JavaParser(configuration);
    }

    public UsageSearchResult findTargetUsages(String target) throws IOException {
        validateTarget(target);
        List<UsageMatch> matches = new ArrayList<>();

        Files.walkFileTree(projectRoot, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                if (!directory.equals(projectRoot)
                        && EXCLUDED_DIRECTORIES.contains(directory.getFileName().toString())) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (attributes.isRegularFile() && file.getFileName().toString().endsWith(".java")) {
                    inspectFile(file, target, matches);
                }
                return FileVisitResult.CONTINUE;
            }
        });

        matches.sort(MATCH_ORDER);
        return new UsageSearchResult(target, !matches.isEmpty(), matches.size(), List.copyOf(matches));
    }

    public static void validateTarget(String target) {
        if (target == null || target.isBlank()) {
            throw new IllegalArgumentException("target must not be empty");
        }
    }

    private void inspectFile(Path javaFile, String target, List<UsageMatch> matches) throws IOException {
        CompilationUnit compilationUnit = parse(javaFile);
        String relativePath = toPortableRelativePath(javaFile);
        String fileName = javaFile.getFileName().toString();

        for (VariableDeclarator variable : compilationUnit.findAll(VariableDeclarator.class)) {
            UsageType usageType = variable.getParentNode()
                    .map(parent -> parent instanceof FieldDeclaration ? UsageType.FIELD
                            : parent instanceof VariableDeclarationExpr ? UsageType.LOCAL_VARIABLE : null)
                    .orElse(null);
            if (usageType != null) {
                addIdentifierMatch(matches, target, variable.getNameAsString(), variable,
                        usageType, fileName, relativePath);
            }
        }

        for (Parameter parameter : compilationUnit.findAll(Parameter.class)) {
            addIdentifierMatch(matches, target, parameter.getNameAsString(), parameter,
                    UsageType.PARAMETER, fileName, relativePath);
        }

        for (MethodDeclaration method : compilationUnit.findAll(MethodDeclaration.class)) {
            addIdentifierMatch(matches, target, method.getNameAsString(), method.getName(),
                    UsageType.METHOD_NAME, fileName, relativePath);
        }

        for (MethodCallExpr methodCall : compilationUnit.findAll(MethodCallExpr.class)) {
            addIdentifierMatch(matches, target, methodCall.getNameAsString(), methodCall.getName(),
                    UsageType.METHOD_NAME, fileName, relativePath);
        }

        for (StringLiteralExpr literal : compilationUnit.findAll(StringLiteralExpr.class)) {
            for (TextMatch textMatch : findLiteralMatches(literal.asString(), target)) {
                matches.add(toUsageMatch(
                        fileName,
                        relativePath,
                        literal,
                        UsageType.STRING_LITERAL,
                        textMatch.matchType(),
                        textMatch.matchedText()));
            }
        }
    }

    private void addIdentifierMatch(
            List<UsageMatch> matches,
            String target,
            String identifier,
            Node node,
            UsageType usageType,
            String fileName,
            String relativePath) {
        MatchType matchType = matchIdentifier(identifier, target);
        if (matchType != null) {
            matches.add(toUsageMatch(fileName, relativePath, node, usageType, matchType, identifier));
        }
    }

    private UsageMatch toUsageMatch(
            String fileName,
            String relativePath,
            Node node,
            UsageType usageType,
            MatchType matchType,
            String matchedText) {
        return new UsageMatch(
                fileName,
                relativePath,
                enclosingTypeName(node),
                enclosingMethodName(node),
                node.getBegin().map(position -> position.line).orElse(-1),
                usageType,
                matchType,
                matchedText);
    }

    private MatchType matchIdentifier(String identifier, String target) {
        if (identifier.equals(target)) {
            return MatchType.EXACT;
        }
        if (identifier.equalsIgnoreCase(target)) {
            return MatchType.CASE_INSENSITIVE_EXACT;
        }
        if (identifier.toLowerCase(Locale.ROOT).contains(target.toLowerCase(Locale.ROOT))) {
            return MatchType.CONTAINS;
        }
        return null;
    }

    private List<TextMatch> findLiteralMatches(String value, String target) {
        List<TextMatch> matches = new ArrayList<>();
        int maximumStart = value.length() - target.length();
        for (int index = 0; index <= maximumStart;) {
            if (!value.regionMatches(true, index, target, 0, target.length())) {
                index++;
                continue;
            }

            int end = index + target.length();
            boolean containedInWord = (index > 0 && Character.isJavaIdentifierPart(value.charAt(index - 1)))
                    || (end < value.length() && Character.isJavaIdentifierPart(value.charAt(end)));
            if (containedInWord) {
                int wordStart = index;
                while (wordStart > 0 && Character.isJavaIdentifierPart(value.charAt(wordStart - 1))) {
                    wordStart--;
                }
                int wordEnd = end;
                while (wordEnd < value.length() && Character.isJavaIdentifierPart(value.charAt(wordEnd))) {
                    wordEnd++;
                }
                matches.add(new TextMatch(MatchType.CONTAINS, value.substring(wordStart, wordEnd)));
            } else {
                String matchedText = value.substring(index, end);
                MatchType matchType = matchedText.equals(target)
                        ? MatchType.EXACT : MatchType.CASE_INSENSITIVE_EXACT;
                matches.add(new TextMatch(matchType, matchedText));
            }
            index = end;
        }
        return matches;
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

    private String enclosingTypeName(Node node) {
        Node current = node;
        while (current != null) {
            if (current instanceof TypeDeclaration<?> typeDeclaration) {
                return typeDeclaration.getNameAsString();
            }
            current = current.getParentNode().orElse(null);
        }
        return null;
    }

    private String enclosingMethodName(Node node) {
        Node current = node;
        while (current != null) {
            if (current instanceof MethodDeclaration methodDeclaration) {
                return methodDeclaration.getNameAsString();
            }
            if (current instanceof ConstructorDeclaration constructorDeclaration) {
                return constructorDeclaration.getNameAsString();
            }
            current = current.getParentNode().orElse(null);
        }
        return null;
    }

    private String toPortableRelativePath(Path file) {
        return projectRoot.relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    private record TextMatch(MatchType matchType, String matchedText) {
    }

    public enum UsageType {
        FIELD,
        PARAMETER,
        LOCAL_VARIABLE,
        METHOD_NAME,
        STRING_LITERAL
    }

    public enum MatchType {
        EXACT,
        CASE_INSENSITIVE_EXACT,
        CONTAINS
    }

    public record UsageMatch(
            String fileName,
            String relativePath,
            String className,
            String methodName,
            int line,
            UsageType usageType,
            MatchType matchType,
            String matchedText) {
    }

    public record UsageSearchResult(String target, boolean found, int count, List<UsageMatch> matches) {
        public UsageSearchResult {
            matches = List.copyOf(matches);
        }
    }
}
