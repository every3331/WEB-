package com.dongjian.provider;

/**
 * 一次模型解析结果：provider + modelId + baseURL + 仅本次请求使用的 key。
 * 不覆盖 toString，避免 API Key 被意外打印。
 */
public class ResolvedModel {

    private final ProviderDef provider;
    private final String modelId;
    private final String baseURL;
    private final String apiKey;

    public ResolvedModel(ProviderDef provider, String modelId, String baseURL, String apiKey) {
        this.provider = provider;
        this.modelId = modelId;
        this.baseURL = baseURL;
        this.apiKey = apiKey;
    }

    public ProviderDef getProvider() {
        return provider;
    }

    public String getModelId() {
        return modelId;
    }

    public String getBaseURL() {
        return baseURL;
    }

    public String getApiKey() {
        return apiKey;
    }

    @Override
    public String toString() {
        return "ResolvedModel{provider=" + (provider == null ? null : provider.getId())
                + ", modelId='" + modelId + "'}";
    }
}
