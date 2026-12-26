package com.dongjian.web;

import com.dongjian.provider.KeyOverrides;
import com.dongjian.provider.ProviderRegistry;
import com.dongjian.provider.ResolvedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ModelsController {

    private final ProviderRegistry providers;

    public ModelsController(ProviderRegistry providers) {
        this.providers = providers;
    }

    @GetMapping("/models")
    public Map<String, Object> models() {
        List<Map<String, Object>> publicProviders = providers.publicProviders();
        ResolvedModel def = providers.resolveModel(null, null, KeyOverrides.empty());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("localEngine", true);
        out.put("providers", publicProviders);
        if (def == null) {
            out.put("default", null);
        } else {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("provider", def.getProvider().getId());
            d.put("model", def.getModelId());
            out.put("default", d);
        }
        return out;
    }
}
