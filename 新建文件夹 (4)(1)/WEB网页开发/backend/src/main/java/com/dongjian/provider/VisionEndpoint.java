package com.dongjian.provider;

public class VisionEndpoint {

    private final ProviderDef provider;
    private final String modelId;
    private final String baseURL;
    private final String apiKey;

    public VisionEndpoint(ProviderDef provider, String modelId, String baseURL, String apiKey) {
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
        return "VisionEndpoint{provider=" + (provider == null ? null : provider.getId())
                + ", modelId='" + modelId + "'}";
    }
}
