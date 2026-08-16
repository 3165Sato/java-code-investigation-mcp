package org.example.mcp.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaFileSearchServiceTest {
    @TempDir
    Path projectRoot;

    @Test
    void findsAnExactJavaFilename() throws IOException {
        Path expected = projectRoot.resolve("src/main/java/example/DbInvoiceService.java");
        Files.createDirectories(expected.getParent());
        Files.createFile(expected);
        Files.createFile(expected.resolveSibling("MyDbInvoiceService.java"));
        JavaFileSearchService.SearchResult result = service().findJavaFile("DbInvoiceService.java");
        assertTrue(result.found());
        assertEquals(1, result.count());
        assertEquals(List.of("src/main/java/example/DbInvoiceService.java"), result.matches());
    }

    @Test
    void returnsNormalEmptyResultWhenFilenameDoesNotExist() throws IOException {
        JavaFileSearchService.SearchResult result = service().findJavaFile("DefinitelyNotExists.java");
        assertFalse(result.found());
        assertEquals(0, result.count());
        assertTrue(result.matches().isEmpty());
    }

    @Test
    void returnsEveryDuplicateInSortedOrder() throws IOException {
        createFile("z/DbInvoice.java");
        createFile("a/nested/DbInvoice.java");
        JavaFileSearchService.SearchResult result = service().findJavaFile("DbInvoice.java");
        assertEquals(2, result.count());
        assertEquals(List.of("a/nested/DbInvoice.java", "z/DbInvoice.java"), result.matches());
    }

    @Test
    void skipsEveryExcludedDirectory() throws IOException {
        List<String> excluded = List.of(
                ".git", ".idea", ".vscode", "target", "build", ".gradle", "node_modules");
        for (String directory : excluded) {
            createFile(directory + "/nested/Hidden.java");
        }
        createFile("src/Visible.java");
        JavaFileSearchService.SearchResult hidden = service().findJavaFile("Hidden.java");
        JavaFileSearchService.SearchResult visible = service().findJavaFile("Visible.java");
        assertFalse(hidden.found());
        assertEquals(List.of("src/Visible.java"), visible.matches());
    }

    @Test
    void rejectsInvalidFilenames() {
        List<String> invalidNames = List.of(
                "", "   ", ".java", "DbInvoiceService", "src/DbInvoiceService.java",
                "..\\DbInvoiceService.java", "C:\\work\\DbInvoiceService.java");
        for (String invalidName : invalidNames) {
            assertThrows(IllegalArgumentException.class, () -> service().findJavaFile(invalidName), invalidName);
        }
    }

    private JavaFileSearchService service() {
        return new JavaFileSearchService(projectRoot);
    }

    private void createFile(String relativePath) throws IOException {
        Path file = projectRoot.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.createFile(file);
    }
}
