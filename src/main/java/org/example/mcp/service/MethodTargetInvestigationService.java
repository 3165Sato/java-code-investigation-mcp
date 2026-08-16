package org.example.mcp.service;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

/** Orchestrates existing deterministic services for one method/target investigation. */
public final class MethodTargetInvestigationService {

    private final JavaFileSearchService fileSearchService;
    private final JavaMethodInspectionService methodInspectionService;
    private final TargetUsageSearchService targetUsageSearchService;

    public MethodTargetInvestigationService(
            JavaFileSearchService fileSearchService,
            JavaMethodInspectionService methodInspectionService,
            TargetUsageSearchService targetUsageSearchService) {
        this.fileSearchService = Objects.requireNonNull(fileSearchService, "fileSearchService must not be null");
        this.methodInspectionService = Objects.requireNonNull(
                methodInspectionService, "methodInspectionService must not be null");
        this.targetUsageSearchService = Objects.requireNonNull(
                targetUsageSearchService, "targetUsageSearchService must not be null");
    }

    public InvestigationResult investigate(String fileName, String methodName, String target) throws IOException {
        JavaFileSearchService.validateFileName(fileName);
        JavaMethodInspectionService.validateMethodName(methodName);
        TargetUsageSearchService.validateTarget(target);

        JavaFileSearchService.SearchResult fileSearch = fileSearchService.findJavaFile(fileName);
        FileStage fileStage = FileStage.from(fileSearch);
        if (!fileSearch.found()) {
            return InvestigationResult.stopped(
                    fileStage,
                    MethodStage.notExecuted(methodName),
                    TargetStage.notExecuted(target),
                    StopStage.FILE,
                    "Starting Java file was not found under JAVA_PROJECT_ROOT");
        }
        if (fileSearch.count() > 1) {
            return InvestigationResult.stopped(
                    fileStage,
                    MethodStage.notExecuted(methodName),
                    TargetStage.notExecuted(target),
                    StopStage.FILE,
                    "Starting Java filename is ambiguous because multiple files matched");
        }

        JavaMethodInspectionService.InspectionResult inspection =
                methodInspectionService.inspectMethod(fileName, methodName);
        MethodStage methodStage = MethodStage.from(inspection);
        if (!inspection.found()) {
            return InvestigationResult.stopped(
                    fileStage,
                    methodStage,
                    TargetStage.notExecuted(target),
                    StopStage.METHOD,
                    "Starting method was not found in the Java file");
        }
        if (inspection.ambiguous()) {
            return InvestigationResult.stopped(
                    fileStage,
                    methodStage,
                    TargetStage.notExecuted(target),
                    StopStage.METHOD,
                    "Starting method is ambiguous because multiple declarations matched");
        }

        TargetUsageSearchService.UsageSearchResult targetUsages =
                targetUsageSearchService.findTargetUsages(target);
        String startingRelativePath = fileSearch.matches().get(0);
        List<TargetUsageSearchService.UsageMatch> inStartMethod = targetUsages.matches().stream()
                .filter(match -> match.relativePath().equals(startingRelativePath)
                        && Objects.equals(match.methodName(), methodName))
                .toList();
        List<TargetUsageSearchService.UsageMatch> outsideStartMethod = targetUsages.matches().stream()
                .filter(match -> !match.relativePath().equals(startingRelativePath)
                        || !Objects.equals(match.methodName(), methodName))
                .toList();
        List<TargetUsageSearchService.UsageMatch> outsideStartMethodSameFile = outsideStartMethod.stream()
                .filter(match -> match.relativePath().equals(startingRelativePath))
                .toList();
        List<String> referencedTypes = inspection.referencedTypes();
        List<TargetUsageSearchService.UsageMatch> outsideStartMethodReferencedTypes = outsideStartMethod.stream()
                .filter(match -> !match.relativePath().equals(startingRelativePath))
                .filter(match -> match.className() != null && referencedTypes.contains(match.className()))
                .toList();
        int outsideStartMethodOtherCount = outsideStartMethod.size()
                - outsideStartMethodSameFile.size()
                - outsideStartMethodReferencedTypes.size();

        return InvestigationResult.completed(
                fileStage,
                methodStage,
                TargetStage.executed(
                        targetUsages,
                        inStartMethod,
                        outsideStartMethod,
                        outsideStartMethodSameFile,
                        referencedTypes,
                        outsideStartMethodReferencedTypes,
                        outsideStartMethodOtherCount));
    }

    public enum StopStage {
        FILE,
        METHOD
    }

    public record FileStage(
            boolean executed,
            boolean found,
            boolean ambiguous,
            int count,
            String relativePath,
            List<String> candidates) {

        public FileStage {
            candidates = List.copyOf(candidates);
        }

        static FileStage from(JavaFileSearchService.SearchResult result) {
            return new FileStage(
                    true,
                    result.found(),
                    result.count() > 1,
                    result.count(),
                    result.count() == 1 ? result.matches().get(0) : null,
                    result.count() > 1 ? result.matches() : List.of());
        }
    }

    public record MethodStage(
            boolean executed,
            boolean found,
            boolean ambiguous,
            String className,
            String methodName,
            String signature,
            Integer startLine,
            Integer endLine,
            String source,
            List<JavaMethodInspectionService.MethodCall> methodCalls,
            int count,
            List<String> candidates) {

        public MethodStage {
            methodCalls = List.copyOf(methodCalls);
            candidates = List.copyOf(candidates);
        }

        static MethodStage from(JavaMethodInspectionService.InspectionResult result) {
            return new MethodStage(
                    true,
                    result.found(),
                    result.ambiguous(),
                    result.className(),
                    result.methodName(),
                    result.signature(),
                    result.startLine(),
                    result.endLine(),
                    result.source(),
                    result.methodCalls(),
                    result.count(),
                    result.candidates());
        }

        static MethodStage notExecuted(String methodName) {
            return new MethodStage(
                    false, false, false, null, methodName, null,
                    null, null, null, List.of(), 0, List.of());
        }
    }

    public record TargetStage(
            boolean executed,
            String target,
            boolean found,
            int count,
            List<TargetUsageSearchService.UsageMatch> inStartMethod,
            List<TargetUsageSearchService.UsageMatch> outsideStartMethod,
            List<TargetUsageSearchService.UsageMatch> outsideStartMethodSameFile,
            List<String> referencedTypes,
            List<TargetUsageSearchService.UsageMatch> outsideStartMethodReferencedTypes,
            int outsideStartMethodOtherCount) {

        public TargetStage {
            inStartMethod = List.copyOf(inStartMethod);
            outsideStartMethod = List.copyOf(outsideStartMethod);
            outsideStartMethodSameFile = List.copyOf(outsideStartMethodSameFile);
            referencedTypes = List.copyOf(referencedTypes);
            outsideStartMethodReferencedTypes = List.copyOf(outsideStartMethodReferencedTypes);
        }

        static TargetStage executed(
                TargetUsageSearchService.UsageSearchResult result,
                List<TargetUsageSearchService.UsageMatch> inStartMethod,
                List<TargetUsageSearchService.UsageMatch> outsideStartMethod,
                List<TargetUsageSearchService.UsageMatch> outsideStartMethodSameFile,
                List<String> referencedTypes,
                List<TargetUsageSearchService.UsageMatch> outsideStartMethodReferencedTypes,
                int outsideStartMethodOtherCount) {
            return new TargetStage(
                    true,
                    result.target(),
                    result.found(),
                    result.count(),
                    inStartMethod,
                    outsideStartMethod,
                    outsideStartMethodSameFile,
                    referencedTypes,
                    outsideStartMethodReferencedTypes,
                    outsideStartMethodOtherCount);
        }

        static TargetStage notExecuted(String target) {
            return new TargetStage(
                    false, target, false, 0,
                    List.of(), List.of(), List.of(), List.of(), List.of(), 0);
        }
    }

    public record InvestigationResult(
            boolean completed,
            StopStage stoppedAt,
            String reason,
            FileStage file,
            MethodStage method,
            TargetStage target) {

        static InvestigationResult completed(FileStage file, MethodStage method, TargetStage target) {
            return new InvestigationResult(true, null, null, file, method, target);
        }

        static InvestigationResult stopped(
                FileStage file,
                MethodStage method,
                TargetStage target,
                StopStage stoppedAt,
                String reason) {
            return new InvestigationResult(false, stoppedAt, reason, file, method, target);
        }
    }
}
