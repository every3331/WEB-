package com.dongjian.ai;

import java.util.List;

public record StreamStepResult(String content, List<ToolCall> toolCalls, String finishReason) {
}
