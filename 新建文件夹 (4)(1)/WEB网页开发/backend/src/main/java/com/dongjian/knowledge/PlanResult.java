package com.dongjian.knowledge;

import java.util.List;

public record PlanResult(
        List<PlanStep> steps,
        int pending,
        String reason
) {
}
