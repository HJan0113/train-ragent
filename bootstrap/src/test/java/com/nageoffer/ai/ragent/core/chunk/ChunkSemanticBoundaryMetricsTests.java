package com.nageoffer.ai.ragent.core.chunk;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nageoffer.ai.ragent.core.chunk.strategy.SpringAiTokenTextChunker;
import com.nageoffer.ai.ragent.core.chunk.strategy.StructureAwareTextChunker;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit-test based semantic boundary metrics for document chunking.
 * <p>
 * The cases model text after Tika extraction. Protected units represent semantic
 * boundaries that should stay intact after Markdown-friendly or token chunking.
 */
class ChunkSemanticBoundaryMetricsTests {

    private static final String DATASET_PROPERTY = "chunk.metrics.dataset";
    private static final String REPORT_PROPERTY = "chunk.metrics.report.path";
    private static final String DEFAULT_DATASET = "classpath:chunk-semantic-boundary-cases.jsonl";
    private static final String DEFAULT_REPORT = "output/chunk-semantic-boundary-report.json";
    private static final String MAX_TRUNCATION_PROPERTY = "chunk.metrics.max.semantic.truncation.rate";
    private static final DateTimeFormatter TS_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void measureSemanticTruncationRate() throws Exception {
        List<SemanticBoundaryCase> cases = loadCases();
        assertThat(cases)
                .as("分块语义边界评测集不能为空")
                .isNotEmpty();

        List<CaseResult> results = new ArrayList<>();
        for (SemanticBoundaryCase testCase : cases) {
            results.add(evaluateCase(testCase));
        }

        Summary summary = summarize(results);
        writeReport(summary, results);
        assertThresholds(summary, results);
    }

    private CaseResult evaluateCase(SemanticBoundaryCase testCase) {
        validateCase(testCase);

        ChunkingMode mode = ChunkingMode.fromValue(testCase.strategy);
        ChunkingStrategy chunker = chunkerFor(mode);
        ChunkingOptions options = mode.createOptions(emptyToMap(testCase.options));
        List<VectorChunk> chunks = chunker.chunk(testCase.sourceText, options);
        List<String> chunkTexts = chunks.stream()
                .map(VectorChunk::getContent)
                .toList();

        List<UnitResult> unitResults = new ArrayList<>();
        for (ProtectedUnit unit : testCase.protectedUnits) {
            boolean sourceContains = testCase.sourceText.contains(unit.text);
            boolean unavoidable = Boolean.TRUE.equals(unit.unavoidable);
            boolean preserved = chunkTexts.stream().anyMatch(content -> content.contains(unit.text));
            unitResults.add(new UnitResult(
                    unit.id,
                    unit.text.length(),
                    sourceContains,
                    unavoidable,
                    preserved,
                    !unavoidable && sourceContains && !preserved
            ));
        }

        long evaluatedUnits = unitResults.stream()
                .filter(unit -> !unit.unavoidable)
                .count();
        long cutUnits = unitResults.stream()
                .filter(UnitResult::cut)
                .count();
        double truncationRate = evaluatedUnits == 0 ? 0.0D : cutUnits * 1.0D / evaluatedUnits;

        return new CaseResult(
                testCase.id,
                mode.getValue(),
                chunks.size(),
                chunkTexts.stream().map(String::length).toList(),
                testCase.protectedUnits.size(),
                evaluatedUnits,
                cutUnits,
                truncationRate,
                testCase.maxSemanticTruncationRate,
                unitResults
        );
    }

    private void validateCase(SemanticBoundaryCase testCase) {
        assertThat(testCase.id).as("case id 不能为空").isNotBlank();
        assertThat(testCase.strategy).as("case=%s strategy 不能为空", testCase.id).isNotBlank();
        assertThat(testCase.sourceText).as("case=%s sourceText 不能为空", testCase.id).isNotBlank();
        assertThat(testCase.protectedUnits).as("case=%s protectedUnits 不能为空", testCase.id).isNotEmpty();
        for (ProtectedUnit unit : testCase.protectedUnits) {
            assertThat(unit.id).as("case=%s protected unit id 不能为空", testCase.id).isNotBlank();
            assertThat(unit.text).as("case=%s unit=%s text 不能为空", testCase.id, unit.id).isNotBlank();
            if (!Boolean.TRUE.equals(unit.unavoidable)) {
                assertThat(testCase.sourceText)
                        .as("case=%s unit=%s 必须出现在 sourceText 中", testCase.id, unit.id)
                        .contains(unit.text);
            }
        }
    }

    private Summary summarize(List<CaseResult> results) {
        Map<String, StrategySummaryBuilder> builders = new LinkedHashMap<>();
        long totalProtectedUnits = 0;
        long totalEvaluatedUnits = 0;
        long totalCutUnits = 0;
        for (CaseResult result : results) {
            StrategySummaryBuilder builder = builders.computeIfAbsent(result.strategy, ignored -> new StrategySummaryBuilder());
            builder.caseCount++;
            builder.protectedUnits += result.protectedUnits;
            builder.evaluatedUnits += result.evaluatedUnits;
            builder.cutUnits += result.cutUnits;

            totalProtectedUnits += result.protectedUnits;
            totalEvaluatedUnits += result.evaluatedUnits;
            totalCutUnits += result.cutUnits;
        }

        Map<String, StrategySummary> byStrategy = new LinkedHashMap<>();
        for (Map.Entry<String, StrategySummaryBuilder> entry : builders.entrySet()) {
            StrategySummaryBuilder builder = entry.getValue();
            byStrategy.put(entry.getKey(), new StrategySummary(
                    builder.caseCount,
                    builder.protectedUnits,
                    builder.evaluatedUnits,
                    builder.cutUnits,
                    rate(builder.cutUnits, builder.evaluatedUnits)
            ));
        }

        return new Summary(
                results.size(),
                totalProtectedUnits,
                totalEvaluatedUnits,
                totalCutUnits,
                rate(totalCutUnits, totalEvaluatedUnits),
                byStrategy
        );
    }

    private void assertThresholds(Summary summary, List<CaseResult> results) {
        double globalMax = doubleProperty(MAX_TRUNCATION_PROPERTY, 0.0D);
        assertThat(summary.semanticTruncationRate)
                .as("整体语义截断率必须 <= %.4f", globalMax)
                .isLessThanOrEqualTo(globalMax);

        for (CaseResult result : results) {
            double caseMax = result.maxSemanticTruncationRate == null
                    ? globalMax
                    : result.maxSemanticTruncationRate;
            assertThat(result.semanticTruncationRate)
                    .as("case=%s 语义截断率必须 <= %.4f", result.id, caseMax)
                    .isLessThanOrEqualTo(caseMax);
        }
    }

    private ChunkingStrategy chunkerFor(ChunkingMode mode) {
        return switch (mode) {
            case STRUCTURE_AWARE -> new StructureAwareTextChunker();
            case SPRING_AI_TOKEN -> new SpringAiTokenTextChunker();
            default -> throw new IllegalArgumentException("不支持语义边界评测的分块策略: " + mode.getValue());
        };
    }

    private List<SemanticBoundaryCase> loadCases() throws IOException {
        String location = System.getProperty(DATASET_PROPERTY, DEFAULT_DATASET);
        List<String> lines = readLines(location);
        List<SemanticBoundaryCase> cases = new ArrayList<>();
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            cases.add(objectMapper.readValue(line, SemanticBoundaryCase.class));
        }
        return cases;
    }

    private List<String> readLines(String location) throws IOException {
        if (location.startsWith("classpath:")) {
            String resourceName = location.substring("classpath:".length());
            try (InputStream input = Thread.currentThread().getContextClassLoader().getResourceAsStream(resourceName)) {
                assertThat(input)
                        .as("classpath 评测集不存在: %s", location)
                        .isNotNull();
                return new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
            }
        }
        return Files.readAllLines(Path.of(location), StandardCharsets.UTF_8);
    }

    private void writeReport(Summary summary, List<CaseResult> results) {
        String reportPath = System.getProperty(REPORT_PROPERTY, DEFAULT_REPORT);
        Report report = new Report(summary, results);
        try {
            Path path = Path.of(reportPath);
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            backupExistingReport(path, "chunk-semantic-boundary-report");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), report);
        } catch (IOException e) {
            throw new UncheckedIOException("写入分块语义边界评测报告失败: " + reportPath, e);
        }
    }

    private void backupExistingReport(Path reportPath, String prefix) throws IOException {
        if (!Files.exists(reportPath)) {
            return;
        }
        Path backupDir = Path.of("output", "backups");
        Files.createDirectories(backupDir);
        Path backupPath = backupDir.resolve(prefix + "-before-" + LocalDateTime.now().format(TS_FORMATTER) + ".json");
        Files.copy(reportPath, backupPath, StandardCopyOption.REPLACE_EXISTING);
    }

    private Map<String, Object> emptyToMap(Map<String, Object> values) {
        return values == null ? Map.of() : values;
    }

    private double rate(long numerator, long denominator) {
        return denominator == 0 ? 0.0D : numerator * 1.0D / denominator;
    }

    private double doubleProperty(String key, double defaultValue) {
        String value = System.getProperty(key);
        if (StrUtil.isBlank(value)) {
            return defaultValue;
        }
        return Double.parseDouble(value);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class SemanticBoundaryCase {
        public String id;
        public String strategy;
        public String sourceText;
        public Map<String, Object> options = Collections.emptyMap();
        public List<ProtectedUnit> protectedUnits = Collections.emptyList();
        public Double maxSemanticTruncationRate;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class ProtectedUnit {
        public String id;
        public String text;
        public Boolean unavoidable;
    }

    private static final class StrategySummaryBuilder {
        private long caseCount;
        private long protectedUnits;
        private long evaluatedUnits;
        private long cutUnits;
    }

    record UnitResult(String id,
                      int length,
                      boolean sourceContains,
                      boolean unavoidable,
                      boolean preserved,
                      boolean cut) {
    }

    record CaseResult(String id,
                      String strategy,
                      int chunkCount,
                      List<Integer> chunkLengths,
                      long protectedUnits,
                      long evaluatedUnits,
                      long cutUnits,
                      double semanticTruncationRate,
                      Double maxSemanticTruncationRate,
                      List<UnitResult> units) {
    }

    record StrategySummary(long caseCount,
                           long protectedUnits,
                           long evaluatedUnits,
                           long cutUnits,
                           double semanticTruncationRate) {
    }

    record Summary(int totalCases,
                   long protectedUnits,
                   long evaluatedUnits,
                   long cutUnits,
                   double semanticTruncationRate,
                   Map<String, StrategySummary> byStrategy) {
    }

    record Report(Summary summary, List<CaseResult> cases) {
    }
}
