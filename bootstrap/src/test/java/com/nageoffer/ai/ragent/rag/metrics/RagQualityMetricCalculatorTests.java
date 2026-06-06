package com.nageoffer.ai.ragent.rag.metrics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RagQualityMetricCalculatorTests {

    @Test
    void recallAtCountsReferenceCoverageWithinTopK() {
        List<String> retrieved = List.of("DOC_A", "DOC_B", "DOC_C", "DOC_D");
        List<String> references = List.of("DOC_B", "DOC_D");

        assertThat(RagQualityMetricCalculator.recallAt(retrieved, references, 1)).isEqualTo(0.0D);
        assertThat(RagQualityMetricCalculator.recallAt(retrieved, references, 3)).isEqualTo(0.5D);
        assertThat(RagQualityMetricCalculator.recallAt(retrieved, references, 10)).isEqualTo(1.0D);
    }

    @Test
    void top1AccuracyUsesAcceptedIntentIds() {
        assertThat(RagQualityMetricCalculator.top1Matches("train-docker", List.of("train-docker"))).isTrue();
        assertThat(RagQualityMetricCalculator.top1Matches("train-linux", List.of("train-docker"))).isFalse();
        assertThat(RagQualityMetricCalculator.accuracy(3, 4)).isEqualTo(0.75D);
    }
}
