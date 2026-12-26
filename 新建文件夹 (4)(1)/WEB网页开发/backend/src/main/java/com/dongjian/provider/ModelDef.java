package com.dongjian.provider;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 与旧版 web/lib/server/providers.ts 的 ModelDef 保持一致。
 * 未设置的标记（vision/reasoning/fallback/free）不序列化，避免改变 /api/models 的字段形态。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ModelDef(
        String id,
        String label,
        Boolean vision,
        Boolean reasoning,
        String note,
        Boolean fallback,
        Boolean free
) {

    public static ModelDef text(String id, String label, String note) {
        return new ModelDef(id, label, null, null, note, null, null);
    }

    public static ModelDef freeText(String id, String label, String note) {
        return new ModelDef(id, label, null, null, note, null, Boolean.TRUE);
    }

    public static ModelDef vision(String id, String label, String note, Boolean free, Boolean fallback) {
        return new ModelDef(id, label, Boolean.TRUE, null, note, fallback, free);
    }

    public static ModelDef reasoning(String id, String label, String note) {
        return new ModelDef(id, label, null, Boolean.TRUE, note, null, null);
    }

    public static ModelDef withFlags(String id, String label, String note, Boolean vision, Boolean reasoning,
                                     Boolean fallback, Boolean free) {
        return new ModelDef(id, label, vision, reasoning, note, fallback, free);
    }
}
