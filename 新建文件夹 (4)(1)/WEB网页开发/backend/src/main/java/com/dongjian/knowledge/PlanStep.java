package com.dongjian.knowledge;

public record PlanStep(
        int order,
        String id,
        String code,
        String label,
        String level,
        String book,
        int mastery,
        int evOk,
        int evN,
        String why,
        boolean broken
) {
}
