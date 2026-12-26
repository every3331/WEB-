package com.dongjian.knowledge;

import java.util.List;
import java.util.Map;

public record QuestionInfo(
        String id,
        String nodeId,
        String errorType,
        String stem,
        List<Option> options,
        String answer,
        Map<String, String> why,
        List<String> steps
) {
    /** 旧版找题命中时返回的 trap：Object.values(q.why)[0]。 */
    public String firstTrap() {
        if (why == null || why.isEmpty()) {
            return null;
        }
        return why.values().iterator().next();
    }
}
