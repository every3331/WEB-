package com.dongjian.knowledge;

import java.util.List;

public record NodeInfo(
        String id,
        String label,
        String level,
        String book,
        String chapter,
        String code,
        String prereq,
        List<String> kw,
        Integer m,
        String chKey
) {
}
