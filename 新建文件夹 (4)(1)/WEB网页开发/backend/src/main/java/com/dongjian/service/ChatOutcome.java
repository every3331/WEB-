package com.dongjian.service;

/**
 * ChatService.prepare() 的结果：本地直出 SSE，或模型流（首事件已预读）。
 */
public class ChatOutcome {

    private final boolean model;
    private final String localText;
    private final String fallback;
    private final String provider;
    private final String modelId;
    private final ChatStream stream;

    private ChatOutcome(boolean model, String localText, String fallback, String provider, String modelId,
                        ChatStream stream) {
        this.model = model;
        this.localText = localText;
        this.fallback = fallback;
        this.provider = provider;
        this.modelId = modelId;
        this.stream = stream;
    }

    public static ChatOutcome local(String text, String fallback) {
        return new ChatOutcome(false, text, fallback, null, null, null);
    }

    public static ChatOutcome model(String provider, String modelId, ChatStream stream) {
        return new ChatOutcome(true, null, null, provider, modelId, stream);
    }

    public boolean isModel() {
        return model;
    }

    public String localText() {
        return localText;
    }

    public String fallback() {
        return fallback;
    }

    public String provider() {
        return provider;
    }

    public String modelId() {
        return modelId;
    }

    public ChatStream stream() {
        return stream;
    }
}
