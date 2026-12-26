package com.dongjian.knowledge;

import java.util.List;

public record PaperQuestionInfo(
        int year,
        String source,
        String stem,
        List<Option> options,
        String answer,
        List<String> steps,
        List<String> babySteps,
        String babyTrap
) {
    public List<String> effectiveSteps() {
        if (steps != null && !steps.isEmpty()) {
            return steps;
        }
        return babySteps == null ? List.of() : babySteps;
    }
}
