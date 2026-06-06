package com.nageoffer.ai.ragent.rag.metrics;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nageoffer.ai.ragent.framework.convention.ChatMessage;
import com.nageoffer.ai.ragent.infra.token.HeuristicTokenCounterService;
import com.nageoffer.ai.ragent.infra.token.TokenCounterService;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit-test based metrics for 15-turn conversation memory compression.
 * <p>
 * Accuracy retention is measured as required-fact coverage after applying a
 * persisted summary plus a sliding window of the latest N turns.
 */
class ConversationMemoryQualityMetricsTests {

    private static final String DATASET_PROPERTY = "memory.metrics.dataset";
    private static final String REPORT_PROPERTY = "memory.metrics.report.path";
    private static final String DEFAULT_DATASET = "classpath:conversation-memory-15turn-cases.jsonl";
    private static final String DEFAULT_REPORT = "output/conversation-memory-metrics-report.json";
    private static final String MIN_TOKEN_SAVING_PROPERTY = "memory.metrics.min.token.saving.rate";
    private static final String MIN_ACCURACY_RETENTION_PROPERTY = "memory.metrics.min.answer.accuracy.retention.rate";
    private static final DateTimeFormatter TS_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final TokenCounterService tokenCounterService = new HeuristicTokenCounterService();

    @Test
    void measureTokenSavingAndAccuracyRetentionForFifteenTurns() throws Exception {
        List<MemoryCase> cases = loadCases();
        assertThat(cases)
                .as("15轮会话记忆评测集不能为空")
                .isNotEmpty();

        List<CaseResult> results = new ArrayList<>();
        for (MemoryCase testCase : cases) {
            results.add(evaluateCase(testCase));
        }

        Summary summary = summarize(results);
        writeReport(summary, results);
        assertThresholds(results);
    }

    private CaseResult evaluateCase(MemoryCase testCase) {
        validateCase(testCase);

        int historyKeepTurns = testCase.historyKeepTurns == null ? 4 : testCase.historyKeepTurns;
        List<ChatMessage> fullHistory = expandTurns(testCase.turns);
        List<ChatMessage> compressedHistory = buildCompressedHistory(testCase, historyKeepTurns);

        String fullContext = renderContext(fullHistory, testCase.finalQuestion);
        String compressedContext = renderContext(compressedHistory, testCase.finalQuestion);
        int fullTokens = countTokens(fullContext);
        int compressedTokens = countTokens(compressedContext);

        double tokenSavingRate = fullTokens == 0
                ? 0.0D
                : 1.0D - compressedTokens * 1.0D / fullTokens;
        double fullFactCoverage = factCoverage(fullContext, testCase.expectedFacts);
        double compressedFactCoverage = factCoverage(compressedContext, testCase.expectedFacts);
        double accuracyRetentionRate = fullFactCoverage == 0.0D
                ? 0.0D
                : compressedFactCoverage / fullFactCoverage;

        List<String> missingCompressedFacts = testCase.expectedFacts.stream()
                .filter(fact -> !compressedContext.contains(fact))
                .toList();

        return new CaseResult(
                testCase.id,
                testCase.turns.size(),
                historyKeepTurns,
                fullTokens,
                compressedTokens,
                tokenSavingRate,
                fullFactCoverage,
                compressedFactCoverage,
                accuracyRetentionRate,
                testCase.minTokenSavingRate,
                testCase.minAccuracyRetentionRate,
                missingCompressedFacts
        );
    }

    private void validateCase(MemoryCase testCase) {
        assertThat(testCase.id).as("case id 不能为空").isNotBlank();
        assertThat(testCase.summary).as("case=%s summary 不能为空", testCase.id).isNotBlank();
        assertThat(testCase.turns).as("case=%s turns 必须是15轮", testCase.id).hasSize(15);
        assertThat(testCase.finalQuestion).as("case=%s finalQuestion 不能为空", testCase.id).isNotBlank();
        assertThat(testCase.expectedFacts).as("case=%s expectedFacts 不能为空", testCase.id).isNotEmpty();
        for (int i = 0; i < testCase.turns.size(); i++) {
            Turn turn = testCase.turns.get(i);
            assertThat(turn.user).as("case=%s 第%d轮 user 不能为空", testCase.id, i + 1).isNotBlank();
            assertThat(turn.assistant).as("case=%s 第%d轮 assistant 不能为空", testCase.id, i + 1).isNotBlank();
        }
    }

    private List<ChatMessage> expandTurns(List<Turn> turns) {
        List<ChatMessage> messages = new ArrayList<>();
        for (Turn turn : turns) {
            messages.add(ChatMessage.user(turn.user));
            messages.add(ChatMessage.assistant(turn.assistant));
        }
        return messages;
    }

    private List<ChatMessage> buildCompressedHistory(MemoryCase testCase, int historyKeepTurns) {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.system(testCase.summary));
        int from = Math.max(0, testCase.turns.size() - historyKeepTurns);
        for (Turn turn : testCase.turns.subList(from, testCase.turns.size())) {
            messages.add(ChatMessage.user(turn.user));
            messages.add(ChatMessage.assistant(turn.assistant));
        }
        return messages;
    }

    private String renderContext(List<ChatMessage> messages, String finalQuestion) {
        StringBuilder builder = new StringBuilder();
        for (ChatMessage message : messages) {
            builder.append(message.getRole().name())
                    .append(": ")
                    .append(message.getContent())
                    .append('\n');
        }
        builder.append(ChatMessage.Role.USER.name())
                .append(": ")
                .append(finalQuestion);
        return builder.toString();
    }

    private int countTokens(String text) {
        Integer tokens = tokenCounterService.countTokens(text);
        return tokens == null ? 0 : tokens;
    }

    private double factCoverage(String context, List<String> expectedFacts) {
        if (expectedFacts == null || expectedFacts.isEmpty()) {
            return 0.0D;
        }
        long hits = expectedFacts.stream()
                .filter(context::contains)
                .count();
        return hits * 1.0D / expectedFacts.size();
    }

    private Summary summarize(List<CaseResult> results) {
        return new Summary(
                results.size(),
                average(results.stream().map(CaseResult::tokenSavingRate).toList()),
                average(results.stream().map(CaseResult::answerAccuracyRetentionRate).toList()),
                average(results.stream().map(CaseResult::compressedFactCoverage).toList()),
                results.stream().mapToInt(CaseResult::fullTokens).sum(),
                results.stream().mapToInt(CaseResult::compressedTokens).sum()
        );
    }

    private void assertThresholds(List<CaseResult> results) {
        double globalMinTokenSaving = doubleProperty(MIN_TOKEN_SAVING_PROPERTY, 0.0D);
        double globalMinAccuracyRetention = doubleProperty(MIN_ACCURACY_RETENTION_PROPERTY, 0.0D);
        for (CaseResult result : results) {
            assertThat(result.fullHistoryFactCoverage)
                    .as("case=%s 全量历史必须覆盖所有关键事实，否则无法作为准确性基线", result.id)
                    .isEqualTo(1.0D);

            double minTokenSaving = Math.max(globalMinTokenSaving,
                    result.minTokenSavingRate == null ? 0.0D : result.minTokenSavingRate);
            assertThat(result.tokenSavingRate)
                    .as("case=%s token节省率必须 >= %.4f", result.id, minTokenSaving)
                    .isGreaterThanOrEqualTo(minTokenSaving);

            double minAccuracyRetention = Math.max(globalMinAccuracyRetention,
                    result.minAccuracyRetentionRate == null ? 0.0D : result.minAccuracyRetentionRate);
            assertThat(result.answerAccuracyRetentionRate)
                    .as("case=%s 回答准确性保持率必须 >= %.4f", result.id, minAccuracyRetention)
                    .isGreaterThanOrEqualTo(minAccuracyRetention);
        }
    }

    private List<MemoryCase> loadCases() throws IOException {
        String location = System.getProperty(DATASET_PROPERTY, DEFAULT_DATASET);
        List<String> lines = readLines(location);
        List<MemoryCase> cases = new ArrayList<>();
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            cases.add(objectMapper.readValue(line, MemoryCase.class));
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
            backupExistingReport(path, "conversation-memory-metrics-report");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), report);
        } catch (IOException e) {
            throw new UncheckedIOException("写入会话记忆评测报告失败: " + reportPath, e);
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

    private double average(List<Double> values) {
        if (values.isEmpty()) {
            return 0.0D;
        }
        return values.stream().mapToDouble(Double::doubleValue).average().orElse(0.0D);
    }

    private double doubleProperty(String key, double defaultValue) {
        String value = System.getProperty(key);
        if (StrUtil.isBlank(value)) {
            return defaultValue;
        }
        return Double.parseDouble(value);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class MemoryCase {
        public String id;
        public Integer historyKeepTurns;
        public String summary;
        public List<Turn> turns = Collections.emptyList();
        public String finalQuestion;
        public List<String> expectedFacts = Collections.emptyList();
        public Double minTokenSavingRate;
        public Double minAccuracyRetentionRate;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Turn {
        public String user;
        public String assistant;
    }

    record CaseResult(String id,
                      int turns,
                      int historyKeepTurns,
                      int fullTokens,
                      int compressedTokens,
                      double tokenSavingRate,
                      double fullHistoryFactCoverage,
                      double compressedFactCoverage,
                      double answerAccuracyRetentionRate,
                      Double minTokenSavingRate,
                      Double minAccuracyRetentionRate,
                      List<String> missingCompressedFacts) {
    }

    record Summary(int totalCases,
                   double averageTokenSavingRate,
                   double averageAnswerAccuracyRetentionRate,
                   double averageCompressedFactCoverage,
                   int totalFullTokens,
                   int totalCompressedTokens) {
    }

    record Report(Summary summary, List<CaseResult> cases) {
    }
}
