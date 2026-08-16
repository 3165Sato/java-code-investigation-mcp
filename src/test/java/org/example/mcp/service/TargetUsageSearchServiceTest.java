package org.example.mcp.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TargetUsageSearchServiceTest {

    @TempDir
    Path projectRoot;

    @Test
    void classifiesDeclarationsMethodNamesAndStringLiterals() throws IOException {
        writeJavaFile("src/UsageSample.java", """
                class UsageSample {
                    private String status;

                    void updateStatus(String STATUS) {
                        String localStatus = "STATUS";
                    }

                    String getStatus() {
                        return status;
                    }
                }
                """);

        TargetUsageSearchService.UsageSearchResult result = service().findTargetUsages("status");

        assertTrue(result.found());
        assertMatch(result, TargetUsageSearchService.UsageType.FIELD,
                TargetUsageSearchService.MatchType.EXACT, "status", 2, null);
        assertMatch(result, TargetUsageSearchService.UsageType.PARAMETER,
                TargetUsageSearchService.MatchType.CASE_INSENSITIVE_EXACT, "STATUS", 4, "updateStatus");
        assertMatch(result, TargetUsageSearchService.UsageType.LOCAL_VARIABLE,
                TargetUsageSearchService.MatchType.CONTAINS, "localStatus", 5, "updateStatus");
        assertMatch(result, TargetUsageSearchService.UsageType.STRING_LITERAL,
                TargetUsageSearchService.MatchType.CASE_INSENSITIVE_EXACT, "STATUS", 5, "updateStatus");
        assertMatch(result, TargetUsageSearchService.UsageType.METHOD_NAME,
                TargetUsageSearchService.MatchType.CONTAINS, "updateStatus", 4, "updateStatus");
        assertMatch(result, TargetUsageSearchService.UsageType.METHOD_NAME,
                TargetUsageSearchService.MatchType.CONTAINS, "getStatus", 8, "getStatus");
    }

    @Test
    void reportsExactAndContainingStringLiteralWords() throws IOException {
        writeJavaFile("src/Literals.java", """
                class Literals {
                    String lower = "status";
                    String upper = "STATUS";
                    String compound = "status_code";
                }
                """);

        TargetUsageSearchService.UsageSearchResult result = service().findTargetUsages("status");

        assertMatch(result, TargetUsageSearchService.UsageType.STRING_LITERAL,
                TargetUsageSearchService.MatchType.EXACT, "status", 2, null);
        assertMatch(result, TargetUsageSearchService.UsageType.STRING_LITERAL,
                TargetUsageSearchService.MatchType.CASE_INSENSITIVE_EXACT, "STATUS", 3, null);
        assertMatch(result, TargetUsageSearchService.UsageType.STRING_LITERAL,
                TargetUsageSearchService.MatchType.CONTAINS, "status_code", 4, null);
    }

    @Test
    void ignoresCommentsAndJavaDoc() throws IOException {
        writeJavaFile("src/CommentsOnly.java", """
                /** status is mentioned only in JavaDoc. */
                class CommentsOnly {
                    // status is mentioned only in a comment.
                    void run() {}
                }
                """);

        TargetUsageSearchService.UsageSearchResult result = service().findTargetUsages("status");

        assertFalse(result.found());
        assertEquals(0, result.count());
        assertTrue(result.matches().isEmpty());
    }

    @Test
    void returnsNormalEmptyResultWhenTargetDoesNotExist() throws IOException {
        writeJavaFile("src/Sample.java", "class Sample { void run() {} }");

        TargetUsageSearchService.UsageSearchResult result = service().findTargetUsages("missingTarget");

        assertFalse(result.found());
        assertEquals(0, result.count());
        assertEquals(List.of(), result.matches());
    }

    private TargetUsageSearchService service() {
        return new TargetUsageSearchService(new JavaFileSearchService(projectRoot));
    }

    private void writeJavaFile(String relativePath, String source) throws IOException {
        Path file = projectRoot.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, source, StandardCharsets.UTF_8);
    }

    private void assertMatch(
            TargetUsageSearchService.UsageSearchResult result,
            TargetUsageSearchService.UsageType usageType,
            TargetUsageSearchService.MatchType matchType,
            String matchedText,
            int line,
            String methodName) {
        assertTrue(result.matches().stream().anyMatch(match ->
                        match.usageType() == usageType
                                && match.matchType() == matchType
                                && match.matchedText().equals(matchedText)
                                && match.line() == line
                                && java.util.Objects.equals(match.methodName(), methodName)),
                () -> "Expected match was not found: " + usageType + '/' + matchType + '/' + matchedText);
    }
}
