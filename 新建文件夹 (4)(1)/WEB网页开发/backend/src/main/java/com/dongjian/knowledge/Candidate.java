package com.dongjian.knowledge;

import java.util.List;

public record Candidate(
        String id,
        String label,
        String code,
        String level,
        String prereq,
        double score,
        String levelLabel,
        String intro,
        List<String> tips
) {
}
