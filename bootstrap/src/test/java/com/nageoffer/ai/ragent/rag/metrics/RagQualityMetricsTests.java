package com.nageoffer.ai.ragent.rag.metrics;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nageoffer.ai.ragent.framework.convention.RetrievedChunk;
import com.nageoffer.ai.ragent.knowledge.dao.entity.KnowledgeChunkDO;
import com.nageoffer.ai.ragent.knowledge.dao.entity.KnowledgeDocumentDO;
import com.nageoffer.ai.ragent.knowledge.dao.mapper.KnowledgeChunkMapper;
import com.nageoffer.ai.ragent.knowledge.dao.mapper.KnowledgeDocumentMapper;
import com.nageoffer.ai.ragent.rag.config.SearchChannelProperties;
import com.nageoffer.ai.ragent.rag.core.intent.IntentResolver;
import com.nageoffer.ai.ragent.rag.core.intent.NodeScore;
import com.nageoffer.ai.ragent.rag.core.retrieve.MultiChannelRetrievalEngine;
import com.nageoffer.ai.ragent.rag.core.rewrite.QueryRewriteService;
import com.nageoffer.ai.ragent.rag.core.rewrite.RewriteResult;
import com.nageoffer.ai.ragent.rag.dto.SubQuestionIntent;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Direct service-level RAG quality check.
 * <p>
 * This test intentionally does not call /rag/eval. It invokes rewrite, intent
 * resolution, and retrieval services directly, then calculates metrics in test code.
 */
@Slf4j
@SpringBootTest(properties = "app.eval.enabled=false")
@EnabledIfSystemProperty(named = "rag.metrics.enabled", matches = "true")
class RagQualityMetricsTests {

    private static final int[] RECALL_KS = {1, 3, 5, 10};
    private static final String DATASET_PROPERTY = "rag.metrics.dataset";
    private static final String REPORT_PROPERTY = "rag.metrics.report.path";

    @Autowired
    private QueryRewriteService queryRewriteService;
    @Autowired
    private IntentResolver intentResolver;
    @Autowired
    private MultiChannelRetrievalEngine retrievalEngine;
    @Autowired
    private SearchChannelProperties searchProperties;
    @Autowired
    private KnowledgeChunkMapper knowledgeChunkMapper;
    @Autowired
    private KnowledgeDocumentMapper knowledgeDocumentMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void measureRecallAtKAndIntentTop1Accuracy() throws Exception {
        List<RagQualityCase> cases = loadCases();
        assertThat(cases)
                .as("评测样本不能为空，请通过 -D%s=... 指定 JSONL 标注集", DATASET_PROPERTY)
                .isNotEmpty();

        int topK = Math.max(maxK(), searchProperties.getDefaultTopK());
        List<CaseResult> results = new ArrayList<>();
        for (RagQualityCase testCase : cases) {
            results.add(evaluateCase(testCase, topK));
        }

        Summary summary = summarize(results);
        logSummary(summary, results);
        writeReport(summary, results);
        assertThresholds(summary);
    }

    private CaseResult evaluateCase(RagQualityCase testCase, int topK) {
        long start = System.currentTimeMillis();
        RewriteResult rewriteResult = queryRewriteService.rewriteWithSplit(testCase.getQuestion(), List.of());
        List<SubQuestionIntent> subIntents = intentResolver.resolve(rewriteResult);
        List<String> predictedIntentLeafIds = extractTopLeafIds(subIntents);
        String predictedTop1Intent = predictedIntentLeafIds.stream()
                .filter(StrUtil::isNotBlank)
                .findFirst()
                .orElse(null);

        List<RetrievedChunk> chunks = retrieveChunksBySubQuestion(subIntents, topK);
        List<String> retrievedDocIds = resolveRetrievedDocIds(chunks);
        Map<Integer, Double> recallAtK = new LinkedHashMap<>();
        for (int k : RECALL_KS) {
            recallAtK.put(k, RagQualityMetricCalculator.recallAt(
                    retrievedDocIds,
                    testCase.getReferenceDocIds(),
                    k
            ));
        }

        boolean intentCorrect = hasIntentLabel(testCase)
                && RagQualityMetricCalculator.top1Matches(predictedTop1Intent, acceptedIntentIds(testCase));
        return CaseResult.builder()
                .id(testCase.getId())
                .question(testCase.getQuestion())
                .expectedIntentLeafIds(new ArrayList<>(acceptedIntentIds(testCase)))
                .predictedIntentLeafIds(predictedIntentLeafIds)
                .intentTop1Correct(intentCorrect)
                .referenceDocIds(emptyToList(testCase.getReferenceDocIds()))
                .retrievedDocIds(retrievedDocIds)
                .recallAtK(recallAtK)
                .latencyMs(System.currentTimeMillis() - start)
                .build();
    }

    private List<RetrievedChunk> retrieveChunksBySubQuestion(List<SubQuestionIntent> subIntents, int topK) {
        if (CollUtil.isEmpty(subIntents)) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        List<RetrievedChunk> merged = new ArrayList<>();
        for (SubQuestionIntent subIntent : subIntents) {
            List<RetrievedChunk> chunks = retrievalEngine.retrieveKnowledgeChannels(List.of(subIntent), topK);
            for (RetrievedChunk chunk : chunks) {
                if (chunk == null || StrUtil.isBlank(chunk.getId())) {
                    continue;
                }
                if (seen.add(chunk.getId())) {
                    merged.add(chunk);
                }
            }
        }
        return merged;
    }

    private List<String> resolveRetrievedDocIds(List<RetrievedChunk> chunks) {
        if (CollUtil.isEmpty(chunks)) {
            return List.of();
        }
        List<String> chunkIds = chunks.stream()
                .map(RetrievedChunk::getId)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();
        if (chunkIds.isEmpty()) {
            return List.of();
        }

        Map<String, String> chunkIdToDocId = new LinkedHashMap<>(resolveDocIdsFromChunkTable(chunkIds));
        if (chunkIdToDocId.size() < chunkIds.size()) {
            resolveDocIdsFromVectorMetadata(chunkIds).forEach(chunkIdToDocId::putIfAbsent);
        }
        List<String> internalDocIds = chunkIdToDocId.values().stream().distinct().toList();
        Map<String, String> internalToBizDocId = internalDocIds.isEmpty()
                ? Map.of()
                : knowledgeDocumentMapper.selectByIds(internalDocIds).stream()
                .filter(doc -> StrUtil.isNotBlank(doc.getId()) && StrUtil.isNotBlank(doc.getDocName()))
                .collect(Collectors.toMap(
                        KnowledgeDocumentDO::getId,
                        doc -> stripExtension(doc.getDocName()),
                        (left, right) -> left
                ));

        Set<String> seenDocIds = new LinkedHashSet<>();
        List<String> docIds = new ArrayList<>();
        for (RetrievedChunk chunk : chunks) {
            String internalDocId = chunkIdToDocId.get(chunk.getId());
            String bizDocId = internalToBizDocId.get(internalDocId);
            if (StrUtil.isNotBlank(bizDocId) && seenDocIds.add(bizDocId)) {
                docIds.add(bizDocId);
            }
        }
        return docIds;
    }

    private Map<String, String> resolveDocIdsFromChunkTable(List<String> chunkIds) {
        return knowledgeChunkMapper.selectByIds(chunkIds).stream()
                .filter(chunk -> StrUtil.isNotBlank(chunk.getId()) && StrUtil.isNotBlank(chunk.getDocId()))
                .collect(Collectors.toMap(
                        KnowledgeChunkDO::getId,
                        KnowledgeChunkDO::getDocId,
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private Map<String, String> resolveDocIdsFromVectorMetadata(List<String> chunkIds) {
        if (CollUtil.isEmpty(chunkIds)) {
            return Map.of();
        }
        String placeholders = chunkIds.stream().map(ignored -> "?").collect(Collectors.joining(","));
        return jdbcTemplate.query(
                "SELECT id, metadata->>'doc_id' AS doc_id FROM t_knowledge_vector WHERE id IN (" + placeholders + ")",
                rs -> {
                    Map<String, String> result = new LinkedHashMap<>();
                    while (rs.next()) {
                        String chunkId = rs.getString("id");
                        String docId = rs.getString("doc_id");
                        if (StrUtil.isNotBlank(chunkId) && StrUtil.isNotBlank(docId)) {
                            result.put(chunkId, docId);
                        }
                    }
                    return result;
                },
                chunkIds.toArray()
        );
    }

    private List<String> extractTopLeafIds(List<SubQuestionIntent> subIntents) {
        if (CollUtil.isEmpty(subIntents)) {
            return List.of();
        }
        return subIntents.stream()
                .map(SubQuestionIntent::nodeScores)
                .map(scores -> CollUtil.isEmpty(scores) ? null : scores.get(0))
                .map(score -> score == null ? null : score.getNode())
                .map(node -> node == null ? null : node.getId())
                .toList();
    }

    private Summary summarize(List<CaseResult> results) {
        long intentCases = results.stream()
                .filter(result -> !result.getExpectedIntentLeafIds().isEmpty())
                .count();
        long intentCorrect = results.stream()
                .filter(result -> !result.getExpectedIntentLeafIds().isEmpty())
                .filter(CaseResult::isIntentTop1Correct)
                .count();
        long retrievalCases = results.stream()
                .filter(result -> !result.getReferenceDocIds().isEmpty())
                .count();
        Map<Integer, Double> recallAtK = new LinkedHashMap<>();
        for (int k : RECALL_KS) {
            double sum = results.stream()
                    .filter(result -> !result.getReferenceDocIds().isEmpty())
                    .mapToDouble(result -> result.getRecallAtK().getOrDefault(k, 0.0D))
                    .sum();
            recallAtK.put(k, retrievalCases == 0 ? 0.0D : sum / retrievalCases);
        }
        return Summary.builder()
                .totalCases(results.size())
                .intentCases(intentCases)
                .intentTop1Correct(intentCorrect)
                .intentTop1Accuracy(RagQualityMetricCalculator.accuracy(intentCorrect, intentCases))
                .retrievalCases(retrievalCases)
                .recallAtK(recallAtK)
                .build();
    }

    private void assertThresholds(Summary summary) {
        assertMetric("intent Top-1 accuracy",
                summary.getIntentTop1Accuracy(),
                doubleProperty("rag.metrics.min.intent.top1", 0.0D));
        for (int k : RECALL_KS) {
            assertMetric("Recall@" + k,
                    summary.getRecallAtK().getOrDefault(k, 0.0D),
                    doubleProperty("rag.metrics.min.recall.at." + k, 0.0D));
        }
    }

    private void assertMetric(String name, double actual, double minExpected) {
        assertThat(actual)
                .as("%s must be >= %.4f", name, minExpected)
                .isGreaterThanOrEqualTo(minExpected);
    }

    private void logSummary(Summary summary, List<CaseResult> results) {
        log.info("""

                ===== RAG Quality Metrics =====
                total cases: {}
                intent cases: {}, top1 correct: {}, top1 accuracy: {}
                retrieval cases: {}
                Recall@1: {}
                Recall@3: {}
                Recall@5: {}
                Recall@10: {}
                ===============================
                """,
                summary.getTotalCases(),
                summary.getIntentCases(),
                summary.getIntentTop1Correct(),
                format(summary.getIntentTop1Accuracy()),
                summary.getRetrievalCases(),
                format(summary.getRecallAtK().getOrDefault(1, 0.0D)),
                format(summary.getRecallAtK().getOrDefault(3, 0.0D)),
                format(summary.getRecallAtK().getOrDefault(5, 0.0D)),
                format(summary.getRecallAtK().getOrDefault(10, 0.0D)));
        for (CaseResult result : results) {
            log.info("case={}, intentPred={}, intentGold={}, retrieved={}, recall={}",
                    result.getId(),
                    result.getPredictedIntentLeafIds(),
                    result.getExpectedIntentLeafIds(),
                    result.getRetrievedDocIds(),
                    result.getRecallAtK());
        }
    }

    private List<RagQualityCase> loadCases() throws IOException {
        String location = System.getProperty(DATASET_PROPERTY);
        assertThat(location)
                .as("请通过 -D%s=classpath:rag-quality-cases.jsonl 或文件路径指定标注集", DATASET_PROPERTY)
                .isNotBlank();

        Resource resource = new DefaultResourceLoader().getResource(location);
        List<String> lines;
        if (resource.exists()) {
            lines = Files.readAllLines(resource.getFile().toPath(), StandardCharsets.UTF_8);
        } else {
            Path path = Path.of(location);
            assertThat(Files.exists(path))
                    .as("标注集不存在: %s", location)
                    .isTrue();
            lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        }

        List<RagQualityCase> cases = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            RagQualityCase testCase = objectMapper.readValue(line, RagQualityCase.class);
            validateCase(testCase, i + 1);
            cases.add(testCase);
        }
        return cases;
    }

    private void validateCase(RagQualityCase testCase, int lineNumber) {
        assertThat(testCase.getQuestion())
                .as("第 %d 行 question 不能为空", lineNumber)
                .isNotBlank();
        assertThat(hasIntentLabel(testCase) || CollUtil.isNotEmpty(testCase.getReferenceDocIds()))
                .as("第 %d 行至少需要 expectedIntentLeafId(s) 或 referenceDocIds", lineNumber)
                .isTrue();
    }

    private void writeReport(Summary summary, List<CaseResult> results) {
        String reportPath = System.getProperty(REPORT_PROPERTY, "output/rag-quality-metrics-report.json");
        Report report = new Report(summary, results);
        try {
            Path path = Path.of(reportPath);
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), report);
            log.info("RAG quality metrics report written to {}", path.toAbsolutePath());
        } catch (IOException e) {
            throw new UncheckedIOException("写入评测报告失败: " + reportPath, e);
        }
    }

    private Set<String> acceptedIntentIds(RagQualityCase testCase) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        if (StrUtil.isNotBlank(testCase.getExpectedIntentLeafId())) {
            ids.add(testCase.getExpectedIntentLeafId());
        }
        if (CollUtil.isNotEmpty(testCase.getExpectedIntentLeafIds())) {
            ids.addAll(testCase.getExpectedIntentLeafIds());
        }
        return ids;
    }

    private boolean hasIntentLabel(RagQualityCase testCase) {
        return !acceptedIntentIds(testCase).isEmpty();
    }

    private List<String> emptyToList(List<String> values) {
        return values == null ? List.of() : values;
    }

    private String stripExtension(String docName) {
        if (docName == null) {
            return null;
        }
        int dot = docName.lastIndexOf('.');
        return dot > 0 && dot < docName.length() - 1 ? docName.substring(0, dot) : docName;
    }

    private int maxK() {
        int max = 0;
        for (int k : RECALL_KS) {
            max = Math.max(max, k);
        }
        return max;
    }

    private double doubleProperty(String key, double defaultValue) {
        String value = System.getProperty(key);
        if (StrUtil.isBlank(value)) {
            return defaultValue;
        }
        return Double.parseDouble(value);
    }

    private String format(double value) {
        return String.format("%.4f", value);
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    static class RagQualityCase {
        private String id;
        private String question;
        private String expectedIntentLeafId;
        private List<String> expectedIntentLeafIds = Collections.emptyList();
        private List<String> referenceDocIds = Collections.emptyList();
    }

    @lombok.Data
    @lombok.Builder
    static class CaseResult {
        private String id;
        private String question;
        private List<String> expectedIntentLeafIds;
        private List<String> predictedIntentLeafIds;
        private boolean intentTop1Correct;
        private List<String> referenceDocIds;
        private List<String> retrievedDocIds;
        private Map<Integer, Double> recallAtK;
        private long latencyMs;
    }

    @lombok.Data
    @lombok.Builder
    static class Summary {
        private int totalCases;
        private long intentCases;
        private long intentTop1Correct;
        private double intentTop1Accuracy;
        private long retrievalCases;
        private Map<Integer, Double> recallAtK;
    }

    record Report(Summary summary, List<CaseResult> cases) {
    }
}
