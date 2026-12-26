package com.dongjian.provider;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 模型平台目录与解析。行为逐项对齐旧版 web/lib/server/providers.ts：
 * - 内置 Provider/模型、baseURL、免费/视觉/fallback 标记完全一致；
 * - PUBLIC_DEMO=1 只保留 free 模型；
 * - BYOK 优先于服务端环境变量；
 * - 指定付费/不存在 modelId 时回落到该 Provider 当前第一个可用模型。
 */
@Component
public class ProviderRegistry {

    private static final Pattern CUSTOM_VISION = Pattern.compile("vl|vision|4o|gpt-4\\.1", Pattern.CASE_INSENSITIVE);
    private static final Pattern TRAILING_SLASHES = Pattern.compile("/+$");

    private final Environment env;
    /** 仅测试使用：按 providerId 覆盖 baseURL；生产为空。 */
    private final Map<String, String> baseUrlOverrides;

    @Autowired
    public ProviderRegistry(Environment env) {
        this(env, Collections.emptyMap());
    }

    public ProviderRegistry(Environment env, Map<String, String> baseUrlOverrides) {
        this.env = env;
        this.baseUrlOverrides = baseUrlOverrides == null ? Collections.emptyMap() : baseUrlOverrides;
    }

    private String prop(String name) {
        String v = env.getProperty(name);
        return v == null ? "" : v;
    }

    private String firstNonEmpty(String... names) {
        for (String name : names) {
            String v = prop(name);
            if (!v.isEmpty()) {
                return v;
            }
        }
        return "";
    }

    private ProviderDef customProvider() {
        String baseURL = firstNonEmpty("LLM_BASE_URL", "AGENT_BASE_URL").replaceAll("/+$", "");
        String model = firstNonEmpty("LLM_MODEL", "AGENT_MODEL");
        if (baseURL.isEmpty() || model.isEmpty()) {
            return null;
        }
        boolean vision = CUSTOM_VISION.matcher(model).find();
        ModelDef m = new ModelDef(model, model, vision ? Boolean.TRUE : null, null, null, null, null);
        return new ProviderDef("custom", "自定义网关", "OpenAI 兼容 /chat/completions",
                "LLM_API_KEY", baseURL, List.of(m), true);
    }

    private List<ProviderDef> builtinProviders() {
        List<ProviderDef> list = new ArrayList<>();

        list.add(new ProviderDef("deepseek", "DeepSeek", "中文数学理解稳定，结构化输出可靠",
                "DEEPSEEK_API_KEY", "https://api.deepseek.com/v1",
                List.of(
                        ModelDef.text("deepseek-chat", "DeepSeek V3", "默认 · 速度快"),
                        ModelDef.reasoning("deepseek-reasoner", "DeepSeek R1", "推理模式 · 更慢")
                ), false));

        list.add(new ProviderDef("qwen", "通义千问", "支持视觉，适合拍照读题",
                "DASHSCOPE_API_KEY", "https://dashscope.aliyuncs.com/compatible-mode/v1",
                List.of(
                        ModelDef.text("qwen-plus", "Qwen Plus", "均衡"),
                        ModelDef.text("qwen-max", "Qwen Max", "更强"),
                        ModelDef.vision("qwen-vl-max", "Qwen VL Max", "视觉读题", null, null),
                        ModelDef.vision("qwen-vl-plus", "Qwen VL Plus", "视觉读题 · 快", null, null)
                ), false));

        list.add(new ProviderDef("kimi", "Kimi", "长上下文，适合整卷分析",
                "MOONSHOT_API_KEY", "https://api.moonshot.cn/v1",
                List.of(
                        ModelDef.text("moonshot-v1-8k", "Moonshot 8K", null),
                        ModelDef.text("kimi-latest", "Kimi Latest", null)
                ), false));

        list.add(new ProviderDef("zhipu", "智谱 GLM", "有免费文本与免费视觉模型（推荐零成本演示）",
                "ZHIPU_API_KEY", "https://open.bigmodel.cn/api/paas/v4",
                List.of(
                        ModelDef.freeText("glm-4-flash-250414", "GLM-4-Flash（免费·稳定）", "免费文本 · 速度快 · 默认推荐"),
                        ModelDef.withFlags("glm-4.7-flash", "GLM-4.7-Flash（免费·易限流）", "免费文本 · 更强，但免费额度常返回 429", null, null, Boolean.FALSE, Boolean.TRUE),
                        ModelDef.vision("glm-4.6v-flash", "GLM-4.6V-Flash（免费视觉）", "免费视觉读题", Boolean.TRUE, null),
                        ModelDef.vision("glm-4.1v-thinking-flash", "GLM-4.1V-Thinking-Flash（免费视觉·备用）", "免费视觉推理 · 4.6V 限流时自动备用", Boolean.TRUE, null),
                        ModelDef.freeText("glm-4.5-flash", "GLM-4.5-Flash（免费）", "免费文本"),
                        ModelDef.withFlags("glm-4-plus", "GLM-4 Plus（付费）", null, null, null, Boolean.FALSE, null),
                        ModelDef.withFlags("glm-4-air", "GLM-4 Air（付费）", "快", null, null, Boolean.FALSE, null)
                ), false));

        list.add(new ProviderDef("siliconflow", "硅基流动", "一个网关托管多家开源模型",
                "SILICONFLOW_API_KEY", "https://api.siliconflow.cn/v1",
                List.of(
                        ModelDef.freeText("THUDM/GLM-Z1-9B-0414", "GLM-Z1-9B（免费）", "免费文本（以平台价格页为准）"),
                        ModelDef.withFlags("deepseek-ai/DeepSeek-V3.2", "DeepSeek V3.2 (SF)", "低价", null, null, Boolean.FALSE, null),
                        ModelDef.withFlags("Qwen/Qwen3.5-27B", "Qwen3.5-27B (SF)", "付费", null, null, Boolean.FALSE, null)
                ), false));

        list.add(new ProviderDef("openai", "OpenAI", "旗舰多模态",
                "OPENAI_API_KEY", "https://api.openai.com/v1",
                List.of(
                        ModelDef.text("gpt-4o-mini", "GPT-4o mini", "快"),
                        ModelDef.vision("gpt-4o", "GPT-4o", "视觉读题", null, null),
                        ModelDef.reasoning("o4-mini", "o4-mini", null)
                ), false));

        return list;
    }

    /** 对应旧版 allProviders()。每次读取环境变量，便于测试与运行时覆盖。 */
    public List<ProviderDef> allProviders() {
        ProviderDef custom = customProvider();
        List<ProviderDef> list = new ArrayList<>();
        if (custom != null) {
            list.add(custom);
        }
        list.addAll(builtinProviders());

        if ("1".equals(prop("PUBLIC_DEMO"))) {
            /* 公网演示模式：只保留免费模型，防止访客选择付费模型消耗账号额度 */
            List<ProviderDef> filtered = new ArrayList<>();
            for (ProviderDef p : list) {
                List<ModelDef> freeModels = p.getModels().stream()
                        .filter(m -> Boolean.TRUE.equals(m.free()))
                        .toList();
                if (!freeModels.isEmpty()) {
                    filtered.add(new ProviderDef(p.getId(), p.getLabel(), p.getNote(), p.getEnvKey(),
                            p.getBaseURL(), freeModels, p.isCustom()));
                }
            }
            list = filtered;
        }

        if (baseUrlOverrides.isEmpty()) {
            return list;
        }
        List<ProviderDef> overridden = new ArrayList<>(list.size());
        for (ProviderDef p : list) {
            String override = baseUrlOverrides.get(p.getId());
            overridden.add(override == null ? p : p.withBaseURL(override));
        }
        return overridden;
    }

    /** 对应旧版 keyOf()：BYOK 优先，其次自定义/平台环境变量。 */
    public String keyOf(ProviderDef p, Map<String, String> overrides) {
        if (overrides != null && overrides.get(p.getId()) != null) {
            String own = overrides.get(p.getId()).trim();
            if (!own.isEmpty()) {
                return own;
            }
        }
        if (p.isCustom()) {
            return firstNonEmpty("LLM_API_KEY", "AGENT_API_KEY");
        }
        return prop(p.getEnvKey());
    }

    /** 对应旧版 publicProviders()：available 仅看服务端环境变量。 */
    public List<Map<String, Object>> publicProviders() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProviderDef p : allProviders()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.getId());
            item.put("label", p.getLabel());
            item.put("note", p.getNote());
            item.put("available", !keyOf(p, KeyOverrides.empty()).isEmpty());
            item.put("models", p.getModels());
            item.put("custom", p.isCustom());
            out.add(item);
        }
        return out;
    }

    /** 对应旧版 resolveModel()：用户所选 → 该 Provider 第一个模型 → 其它已配置 Provider。 */
    public ResolvedModel resolveModel(String providerId, String modelId, Map<String, String> overrides) {
        List<ProviderDef> providers = allProviders();
        ProviderDef requested = providerId != null && !providerId.isEmpty()
                ? providers.stream().filter(p -> p.getId().equals(providerId)).findFirst().orElse(null)
                : null;
        List<ProviderDef> order = new ArrayList<>();
        if (requested != null) {
            order.add(requested);
        }
        for (ProviderDef p : providers) {
            if (p != requested) {
                order.add(p);
            }
        }

        for (ProviderDef p : order) {
            String key = keyOf(p, overrides);
            if (key.isEmpty()) {
                continue;
            }
            String wantedModel;
            if (p == requested && modelId != null && !modelId.isEmpty()
                    && p.getModels().stream().anyMatch(m -> m.id().equals(modelId))) {
                wantedModel = modelId;
            } else {
                wantedModel = p.getModels().isEmpty() ? null : p.getModels().get(0).id();
            }
            if (wantedModel == null) {
                continue;
            }
            return new ResolvedModel(p, wantedModel, p.getBaseURL(), key);
        }
        return null;
    }

    /**
     * 对应旧版 resolveModelChain()：用户所选 → 同网关可回退模型 → 其它已配置网关，最多 limit 个。
     * 视觉模型不进入自动回退；fallback=false 的模型也不进入（用户显式选择的第一个除外）。
     */
    public List<ResolvedModel> resolveModelChain(String providerId, String modelId, int limit,
                                                 Map<String, String> overrides) {
        List<ProviderDef> providers = allProviders();
        ProviderDef requested = providerId != null && !providerId.isEmpty()
                ? providers.stream().filter(p -> p.getId().equals(providerId)).findFirst().orElse(null)
                : null;
        List<ProviderDef> order = new ArrayList<>();
        if (requested != null) {
            order.add(requested);
        }
        for (ProviderDef p : providers) {
            if (p != requested) {
                order.add(p);
            }
        }

        List<ResolvedModel> out = new ArrayList<>();
        for (ProviderDef p : order) {
            String key = keyOf(p, overrides);
            if (key.isEmpty()) {
                continue;
            }
            List<String> safe = p.getModels().stream()
                    .filter(m -> !Boolean.TRUE.equals(m.vision()) && !Boolean.FALSE.equals(m.fallback()))
                    .map(ModelDef::id)
                    .toList();
            String requestedModel = (p == requested && modelId != null && !modelId.isEmpty()
                    && p.getModels().stream().anyMatch(m -> m.id().equals(modelId))) ? modelId : null;
            List<String> ids = new ArrayList<>();
            if (requestedModel != null) {
                ids.add(requestedModel);
                for (String id : safe) {
                    if (!id.equals(requestedModel)) {
                        ids.add(id);
                    }
                }
            } else {
                ids.addAll(safe);
            }
            for (String id : ids) {
                if (out.size() >= limit) {
                    return out;
                }
                out.add(new ResolvedModel(p, id, p.getBaseURL(), key));
            }
        }
        return out;
    }

    /** 对应旧版 resolveVisionModel()：不指定 provider 时取第一个已配置的视觉模型。 */
    public ResolvedModel resolveVisionModel(String providerId, String modelId, Map<String, String> overrides) {
        for (ProviderDef p : allProviders()) {
            if (providerId != null && !providerId.isEmpty() && !p.getId().equals(providerId)) {
                continue;
            }
            String key = keyOf(p, overrides);
            if (key.isEmpty()) {
                continue;
            }
            ModelDef wanted = p.getModels().stream()
                    .filter(m -> Boolean.TRUE.equals(m.vision()) && m.id().equals(modelId))
                    .findFirst()
                    .orElseGet(() -> p.getModels().stream()
                            .filter(m -> Boolean.TRUE.equals(m.vision()))
                            .findFirst().orElse(null));
            if (wanted == null) {
                continue;
            }
            return new ResolvedModel(p, wanted.id(), p.getBaseURL(), key);
        }
        return null;
    }

    /**
     * 对应旧版 visionEndpointChain()：所选视觉模型优先，失败后尝试同网关其它视觉模型。
     * 指定 providerId 时只尝试该 Provider（与旧版一致）。
     */
    public List<VisionEndpoint> visionEndpointChain(String providerId, String modelId,
                                                    Map<String, String> overrides) {
        List<ProviderDef> providers = allProviders();
        ProviderDef requested = providerId != null && !providerId.isEmpty()
                ? providers.stream().filter(p -> p.getId().equals(providerId)).findFirst().orElse(null)
                : null;
        List<ProviderDef> order = new ArrayList<>();
        if (requested != null) {
            order.add(requested);
        }
        for (ProviderDef p : providers) {
            if (p != requested) {
                order.add(p);
            }
        }

        List<VisionEndpoint> out = new ArrayList<>();
        for (ProviderDef p : order) {
            if (providerId != null && !providerId.isEmpty() && !p.getId().equals(providerId)) {
                continue;
            }
            String key = keyOf(p, overrides);
            if (key.isEmpty()) {
                continue;
            }
            List<ModelDef> vis = p.getModels().stream()
                    .filter(m -> Boolean.TRUE.equals(m.vision()))
                    .toList();
            List<ModelDef> sorted = new ArrayList<>();
            if (p == requested && modelId != null && !modelId.isEmpty()) {
                for (ModelDef m : vis) {
                    if (m.id().equals(modelId)) {
                        sorted.add(m);
                    }
                }
                for (ModelDef m : vis) {
                    if (!m.id().equals(modelId)) {
                        sorted.add(m);
                    }
                }
            } else {
                sorted.addAll(vis);
            }
            for (ModelDef m : sorted) {
                out.add(new VisionEndpoint(p, m.id(), p.getBaseURL(), key));
            }
        }
        return out;
    }

    /** 对应旧版 visionEndpoint()。 */
    public VisionEndpoint visionEndpoint(String providerId, String modelId, Map<String, String> overrides) {
        ResolvedModel r = resolveVisionModel(providerId, modelId, overrides);
        if (r == null) {
            return null;
        }
        return new VisionEndpoint(r.getProvider(), r.getModelId(), r.getBaseURL(), r.getApiKey());
    }

    /**
     * 智谱 4.5/4.6/4.7 默认会先做长思考；演示场景默认关闭，ZHIPU_THINKING=enabled 可恢复。
     * 等价于旧版 providers.ts 的 zhipuFetch：仅在请求体 string body 且 model 命中时注入。
     */
    public boolean thinkingEnabled() {
        return "enabled".equals(prop("ZHIPU_THINKING"));
    }

    public static String normalizeBaseUrl(String baseURL) {
        return baseURL == null ? "" : TRAILING_SLASHES.matcher(baseURL).replaceAll("");
    }

    public static String lowercase(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
