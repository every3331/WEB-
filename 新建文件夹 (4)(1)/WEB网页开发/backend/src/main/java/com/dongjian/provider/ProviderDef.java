package com.dongjian.provider;

import java.util.List;

/**
 * 内置 Provider 定义，字段语义与旧版 providers.ts 一致。
 */
public class ProviderDef {

    private final String id;
    private final String label;
    private final String note;
    private final String envKey;
    private final String baseURL;
    private final List<ModelDef> models;
    private final boolean custom;

    public ProviderDef(String id, String label, String note, String envKey, String baseURL,
                       List<ModelDef> models, boolean custom) {
        this.id = id;
        this.label = label;
        this.note = note;
        this.envKey = envKey;
        this.baseURL = baseURL;
        this.models = List.copyOf(models);
        this.custom = custom;
    }

    public ProviderDef withBaseURL(String newBaseURL) {
        if (newBaseURL == null || newBaseURL.equals(baseURL)) {
            return this;
        }
        return new ProviderDef(id, label, note, envKey, newBaseURL, models, custom);
    }

    public String getId() {
        return id;
    }

    public String getLabel() {
        return label;
    }

    public String getNote() {
        return note;
    }

    public String getEnvKey() {
        return envKey;
    }

    public String getBaseURL() {
        return baseURL;
    }

    public List<ModelDef> getModels() {
        return models;
    }

    public boolean isCustom() {
        return custom;
    }
}
