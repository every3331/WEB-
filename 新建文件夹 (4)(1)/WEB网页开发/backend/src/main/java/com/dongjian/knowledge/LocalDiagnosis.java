package com.dongjian.knowledge;

public record LocalDiagnosis(
        String nodeId,
        String errorType,
        double confidence,
        String diagnosis
) {
}
