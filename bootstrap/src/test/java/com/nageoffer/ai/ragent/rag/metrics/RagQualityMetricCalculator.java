package com.nageoffer.ai.ragent.rag.metrics;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * RAG quality metric helpers used by tests.
 */
final class RagQualityMetricCalculator {

    private RagQualityMetricCalculator() {
    }

    static boolean top1Matches(String predicted, Collection<String> expectedIds) {
        if (predicted == null || predicted.isBlank() || expectedIds == null || expectedIds.isEmpty()) {
            return false;
        }
        return expectedIds.contains(predicted);
    }

    static double accuracy(long correct, long total) {
        return total == 0 ? 0.0D : correct * 1.0D / total;
    }

    static double recallAt(List<String> retrievedDocIds, Collection<String> referenceDocIds, int k) {
        if (retrievedDocIds == null || retrievedDocIds.isEmpty()
                || referenceDocIds == null || referenceDocIds.isEmpty()
                || k <= 0) {
            return 0.0D;
        }
        Set<String> references = new HashSet<>(referenceDocIds);
        int limit = Math.min(k, retrievedDocIds.size());
        Set<String> hits = new HashSet<>();
        for (int i = 0; i < limit; i++) {
            String docId = retrievedDocIds.get(i);
            if (docId != null && references.contains(docId)) {
                hits.add(docId);
            }
        }
        return hits.size() * 1.0D / references.size();
    }
}
