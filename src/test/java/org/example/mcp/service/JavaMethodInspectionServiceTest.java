package org.example.mcp.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaMethodInspectionServiceTest {

    @TempDir
    Path projectRoot;

    @Test
    void inspectsUniqueMethodRangeSourceAndMethodCalls() throws IOException {
        writeJavaFile("src/SampleService.java", """
                package example;

                public class SampleService {

                    public String load(int id) {
                        repository.select(id).getResultList();
                        return helper.format(id);
                    }
                }
                """);

        JavaMethodInspectionService.InspectionResult result =
                service().inspectMethod("SampleService.java", "load");

        assertTrue(result.found());
        assertFalse(result.ambiguous());
        assertEquals(1, result.count());
        assertEquals("SampleService", result.className());
        assertEquals("load", result.methodName());
        assertEquals("public String load(int id)", result.signature());
        assertEquals(5, result.startLine());
        assertEquals(8, result.endLine());
        assertTrue(result.source().contains("public String load(int id)"));
        assertTrue(result.source().contains("repository.select(id).getResultList()"));

        Set<String> callNames = result.methodCalls().stream()
                .map(JavaMethodInspectionService.MethodCall::methodName)
                .collect(Collectors.toSet());
        assertEquals(Set.of("select", "getResultList", "format"), callNames);
        assertTrue(result.methodCalls().stream()
                .anyMatch(call -> call.methodName().equals("select")
                        && call.scope().equals("repository")
                        && call.line() == 6));
        assertTrue(result.methodCalls().stream()
                .anyMatch(call -> call.methodName().equals("format")
                        && call.scope().equals("helper")
                        && call.line() == 7));
    }

    @Test
    void extractsSimpleTypesFromRequiredStartingMethodAstLocations() throws IOException {
        writeJavaFile("src/TypeReferences.java", """
                class TypeReferences {
                    ReturnType inspect(ArgumentType argument) {
                        List<GenericType> values = load(ClassLiteralType.class);
                        return null;
                    }
                }
                """);

        JavaMethodInspectionService.InspectionResult result =
                service().inspectMethod("TypeReferences.java", "inspect");

        assertEquals(
                List.of("ReturnType", "ArgumentType", "List", "GenericType", "ClassLiteralType"),
                result.referencedTypes());
    }

    @Test
    void returnsNotFoundWhenMethodDoesNotExist() throws IOException {
        writeJavaFile("src/SampleService.java", "class SampleService { void present() {} }");

        JavaMethodInspectionService.InspectionResult result =
                service().inspectMethod("SampleService.java", "missing");

        assertFalse(result.found());
        assertFalse(result.ambiguous());
        assertEquals(0, result.count());
        assertTrue(result.methodCalls().isEmpty());
        assertTrue(result.referencedTypes().isEmpty());
        assertNull(result.signature());
    }

    @Test
    void returnsNotFoundWhenFileDoesNotExist() throws IOException {
        JavaMethodInspectionService.InspectionResult result =
                service().inspectMethod("MissingService.java", "load");

        assertFalse(result.found());
        assertFalse(result.ambiguous());
        assertEquals("MissingService.java", result.fileName());
        assertEquals(0, result.count());
    }

    @Test
    void returnsAmbiguousCandidatesForOverloads() throws IOException {
        writeJavaFile("src/SampleService.java", """
                class SampleService {
                    void load() {}
                    void load(int id) {}
                }
                """);

        JavaMethodInspectionService.InspectionResult result =
                service().inspectMethod("SampleService.java", "load");

        assertTrue(result.found());
        assertTrue(result.ambiguous());
        assertEquals(2, result.count());
        assertEquals(List.of("void load()", "void load(int id)"), result.candidates());
        assertNull(result.signature());
        assertTrue(result.methodCalls().isEmpty());
        assertTrue(result.referencedTypes().isEmpty());
    }

    private JavaMethodInspectionService service() {
        return new JavaMethodInspectionService(new JavaFileSearchService(projectRoot));
    }

    private void writeJavaFile(String relativePath, String source) throws IOException {
        Path file = projectRoot.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, source, StandardCharsets.UTF_8);
    }
}
