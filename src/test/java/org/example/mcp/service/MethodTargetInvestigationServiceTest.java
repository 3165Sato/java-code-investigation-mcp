package org.example.mcp.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MethodTargetInvestigationServiceTest {

    @TempDir
    Path projectRoot;

    @Test
    void orchestratesAllStagesAndClassifiesUsages() throws IOException {
        writeJavaFile("src/service/StartService.java", """
                class StartService {
                    Entity findById(Long id) {
                        List<Entity> entities = selectBySql(Entity.class, "SELECT STATUS FROM SAMPLE");
                        return entities.get(0);
                    }

                    void updateStatus(String status) {}
                    List<Entity> selectBySql(Class<?> type, String sql) { return null; }
                }
                """);
        writeJavaFile("src/entity/Entity.java", """
                class Entity {
                    private String status;
                    String getStatus() { return status; }
                    void setStatus(String status) { this.status = status; }
                }
                """);
        writeJavaFile("src/entity/OtherEntity.java", """
                class OtherEntity {
                    private String status;
                }
                """);

        MethodTargetInvestigationService.InvestigationResult result =
                service().investigate("StartService.java", "findById", "status");

        assertTrue(result.completed());
        assertNull(result.stoppedAt());
        assertEquals("src/service/StartService.java", result.file().relativePath());
        assertTrue(result.method().found());
        assertFalse(result.method().ambiguous());
        assertEquals("StartService", result.method().className());
        assertTrue(result.method().source().contains("SELECT STATUS FROM SAMPLE"));
        assertEquals(2, result.method().methodCalls().size());
        assertTrue(result.method().methodCalls().stream().anyMatch(call ->
                call.methodName().equals("selectBySql")));
        assertTrue(result.method().methodCalls().stream().anyMatch(call ->
                call.methodName().equals("get")));
        assertTrue(result.target().executed());
        assertTrue(result.target().inStartMethod().stream().anyMatch(match ->
                match.relativePath().equals("src/service/StartService.java")
                        && match.methodName().equals("findById")
                        && match.usageType() == TargetUsageSearchService.UsageType.STRING_LITERAL
                        && match.matchType() == TargetUsageSearchService.MatchType.CASE_INSENSITIVE_EXACT
                        && match.matchedText().equals("STATUS")));
        assertTrue(result.target().outsideStartMethodSameFile().stream().anyMatch(match ->
                Objects.equals(match.methodName(), "updateStatus")));
        assertEquals(java.util.List.of("Entity", "Long", "List"), result.target().referencedTypes());
        assertTrue(result.target().outsideStartMethodReferencedTypes().stream().anyMatch(match ->
                match.className().equals("Entity")
                        && match.usageType() == TargetUsageSearchService.UsageType.FIELD
                        && match.matchedText().equals("status")));
        assertTrue(result.target().outsideStartMethodReferencedTypes().stream().anyMatch(match ->
                match.className().equals("Entity")
                        && Objects.equals(match.methodName(), "getStatus")
                        && match.usageType() == TargetUsageSearchService.UsageType.METHOD_NAME
                        && match.matchedText().equals("getStatus")));
        assertTrue(result.target().outsideStartMethodReferencedTypes().stream().anyMatch(match ->
                match.className().equals("Entity")
                        && Objects.equals(match.methodName(), "setStatus")
                        && match.usageType() == TargetUsageSearchService.UsageType.METHOD_NAME
                        && match.matchedText().equals("setStatus")));
        assertTrue(result.target().outsideStartMethod().stream().anyMatch(match ->
                Objects.equals(match.methodName(), "getStatus")));
        assertTrue(result.target().outsideStartMethodOtherCount() > 0);
        assertTrue(result.target().outsideStartMethodReferencedTypes().stream().noneMatch(match ->
                match.relativePath().equals(result.file().relativePath())));
        assertTrue(result.target().inStartMethod().stream().noneMatch(
                result.target().outsideStartMethodReferencedTypes()::contains));
        assertTrue(result.target().outsideStartMethodSameFile().stream().noneMatch(
                result.target().outsideStartMethodReferencedTypes()::contains));
        assertEquals(result.target().count(),
                result.target().inStartMethod().size() + result.target().outsideStartMethod().size());
        assertEquals(result.target().count(),
                result.target().inStartMethod().size()
                        + result.target().outsideStartMethodSameFile().size()
                        + result.target().outsideStartMethodReferencedTypes().size()
                        + result.target().outsideStartMethodOtherCount());
    }

    @Test
    void stopsWhenStartingFileDoesNotExist() throws IOException {
        MethodTargetInvestigationService.InvestigationResult result =
                service().investigate("Missing.java", "findById", "status");

        assertFalse(result.completed());
        assertEquals(MethodTargetInvestigationService.StopStage.FILE, result.stoppedAt());
        assertFalse(result.file().found());
        assertFalse(result.method().executed());
        assertFalse(result.target().executed());
        assertFalse(result.reason().isBlank());
    }

    @Test
    void stopsWhenStartingFilenameIsAmbiguous() throws IOException {
        writeJavaFile("src/a/Duplicate.java", "class Duplicate { void run() {} }");
        writeJavaFile("src/b/Duplicate.java", "class Duplicate { void run() {} }");

        MethodTargetInvestigationService.InvestigationResult result =
                service().investigate("Duplicate.java", "run", "status");

        assertFalse(result.completed());
        assertEquals(MethodTargetInvestigationService.StopStage.FILE, result.stoppedAt());
        assertTrue(result.file().found());
        assertTrue(result.file().ambiguous());
        assertEquals(2, result.file().count());
        assertFalse(result.method().executed());
        assertFalse(result.target().executed());
    }

    @Test
    void stopsWhenStartingMethodDoesNotExist() throws IOException {
        writeJavaFile("src/Sample.java", "class Sample { void present() {} }");

        MethodTargetInvestigationService.InvestigationResult result =
                service().investigate("Sample.java", "missing", "status");

        assertFalse(result.completed());
        assertEquals(MethodTargetInvestigationService.StopStage.METHOD, result.stoppedAt());
        assertTrue(result.file().found());
        assertTrue(result.method().executed());
        assertFalse(result.method().found());
        assertFalse(result.target().executed());
    }

    @Test
    void stopsWhenStartingMethodIsAmbiguous() throws IOException {
        writeJavaFile("src/Overloaded.java", """
                class Overloaded {
                    void run() {}
                    void run(String value) {}
                }
                """);

        MethodTargetInvestigationService.InvestigationResult result =
                service().investigate("Overloaded.java", "run", "status");

        assertFalse(result.completed());
        assertEquals(MethodTargetInvestigationService.StopStage.METHOD, result.stoppedAt());
        assertTrue(result.method().found());
        assertTrue(result.method().ambiguous());
        assertEquals(2, result.method().count());
        assertEquals(2, result.method().candidates().size());
        assertFalse(result.target().executed());
    }

    @Test
    void completesWithEmptyTargetResult() throws IOException {
        writeJavaFile("src/Sample.java", "class Sample { void run() {} }");

        MethodTargetInvestigationService.InvestigationResult result =
                service().investigate("Sample.java", "run", "notPresent");

        assertTrue(result.completed());
        assertTrue(result.target().executed());
        assertFalse(result.target().found());
        assertEquals(0, result.target().count());
        assertTrue(result.target().inStartMethod().isEmpty());
        assertTrue(result.target().outsideStartMethod().isEmpty());
        assertTrue(result.target().outsideStartMethodSameFile().isEmpty());
        assertTrue(result.target().referencedTypes().isEmpty());
        assertTrue(result.target().outsideStartMethodReferencedTypes().isEmpty());
        assertEquals(0, result.target().outsideStartMethodOtherCount());
    }

    private MethodTargetInvestigationService service() {
        JavaFileSearchService fileSearchService = new JavaFileSearchService(projectRoot);
        return new MethodTargetInvestigationService(
                fileSearchService,
                new JavaMethodInspectionService(fileSearchService),
                new TargetUsageSearchService(fileSearchService));
    }

    private void writeJavaFile(String relativePath, String source) throws IOException {
        Path file = projectRoot.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, source, StandardCharsets.UTF_8);
    }
}
