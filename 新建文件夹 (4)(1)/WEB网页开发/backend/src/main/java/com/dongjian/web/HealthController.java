package com.dongjian.web;

import com.dongjian.knowledge.KnowledgeService;
import com.dongjian.provider.ModelDef;
import com.dongjian.provider.ProviderDef;
import com.dongjian.provider.ProviderRegistry;
import com.dongjian.service.BudgetService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class HealthController {

    private final ProviderRegistry providers;
    private final KnowledgeService knowledge;
    private final BudgetService budget;

    public HealthController(ProviderRegistry providers, KnowledgeService knowledge, BudgetService budget) {
        this.providers = providers;
        this.knowledge = knowledge;
        this.budget = budget;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        int available = 0;
        int vision = 0;
        var all = providers.allProviders();
        for (ProviderDef p : all) {
            if (providers.keyOf(p, Map.of()).isEmpty()) {
                continue;
            }
            available++;
            boolean hasVision = p.getModels().stream().anyMatch(m -> Boolean.TRUE.equals(m.vision()));
            if (hasVision) {
                vision++;
            }
        }
        Map<String, Object> models = new LinkedHashMap<>();
        models.put("providers", all.size());
        models.put("available", available);
        models.put("vision", vision);

        Map<String, Object> knowledgeMap = new LinkedHashMap<>();
        knowledgeMap.put("nodes", knowledge.nodes().size());
        knowledgeMap.put("edges", knowledge.edgeCount());
        knowledgeMap.put("questions", knowledge.questions().size());
        knowledgeMap.put("evalSet", knowledge.evalSet().size());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("app", "洞见 · 学情诊断所");
        out.put("version", "3.0.0");
        out.put("engine", "spring-boot");
        out.put("models", models);
        out.put("budget", budget.budgetState());
        out.put("knowledge", knowledgeMap);
        return out;
    }
}
