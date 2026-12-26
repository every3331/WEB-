package com.dongjian.knowledge;

import java.util.List;

public record Citations(
        String nodeId,
        String label,
        String code,
        String book,
        String chapter,
        String one,
        List<String> pts,
        String trap,
        List<String> tips
) {
}
