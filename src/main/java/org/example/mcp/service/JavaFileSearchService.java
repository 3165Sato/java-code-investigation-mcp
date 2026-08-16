package org.example.mcp.service;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Performs deterministic, read-only filename searches under one project root. */
public final class JavaFileSearchService {
    private static final Set<String> EXCLUDED_DIRECTORIES = Set.of(
            ".git", ".idea", ".vscode", "target", "build", ".gradle", "node_modules");
    private final Path projectRoot;

    public JavaFileSearchService(Path projectRoot) {
        Objects.requireNonNull(projectRoot, "projectRoot must not be null");
        Path normalizedRoot = projectRoot.toAbsolutePath().normalize();
        if (!Files.exists(normalizedRoot)) {
            throw new IllegalArgumentException("JAVA_PROJECT_ROOT does not exist: " + normalizedRoot);
        }
        if (!Files.isDirectory(normalizedRoot)) {
            throw new IllegalArgumentException("JAVA_PROJECT_ROOT is not a directory: " + normalizedRoot);
        }
        this.projectRoot = normalizedRoot;
    }

    public SearchResult findJavaFile(String fileName) throws IOException {
        validateFileName(fileName);
        List<String> matches = new ArrayList<>();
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
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (attributes.isRegularFile() && file.getFileName().toString().equals(fileName)) {
                    matches.add(toPortableRelativePath(file));
                }
                return FileVisitResult.CONTINUE;
            }
        });
        Collections.sort(matches);
        return new SearchResult(fileName, !matches.isEmpty(), matches.size(), List.copyOf(matches));
    }

    public Path projectRoot() {
        return projectRoot;
    }

    public static void validateFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("fileName must not be empty");
        }
        if (!fileName.endsWith(".java") || fileName.length() == ".java".length()) {
            throw new IllegalArgumentException("fileName must be a bare filename ending in .java");
        }
        if (fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0 || fileName.indexOf(':') >= 0) {
            throw new IllegalArgumentException("fileName must not contain a path");
        }
        try {
            Path path = Path.of(fileName);
            if (path.isAbsolute() || path.getNameCount() != 1 || !path.getFileName().toString().equals(fileName)) {
                throw new IllegalArgumentException("fileName must be a bare Java filename");
            }
        } catch (InvalidPathException exception) {
            throw new IllegalArgumentException("fileName is not a valid filename", exception);
        }
    }

    private String toPortableRelativePath(Path file) {
        return projectRoot.relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    public record SearchResult(String fileName, boolean found, int count, List<String> matches) {
        public SearchResult {
            matches = List.copyOf(matches);
        }

        public String asText() {
            StringBuilder output = new StringBuilder()
                    .append("fileName=").append(fileName).append(System.lineSeparator())
                    .append("found=").append(found).append(System.lineSeparator())
                    .append("count=").append(count).append(System.lineSeparator())
                    .append("matches:");
            for (String match : matches) {
                output.append(System.lineSeparator()).append("- ").append(match);
            }
            return output.toString();
        }
    }
}
