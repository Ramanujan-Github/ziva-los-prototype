package com.ram.los.config;

import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.ram.los.enums.Role;
import com.ram.los.enums.RuleOp;

@ConfigurationProperties(prefix = "los")
public record LosProperties(Map<String, ClientConfig> clients) {

    public record ClientConfig(
            String product,
            double roi,
            String trackStartStage,
            String gateStage,
            double maxFoir,
            double maxLtv,
            List<String> tracks,
            List<RuleConfig> rules,
            List<StageConfig> stages,
            DocumentsConfig documents) {}

    public record StageConfig(String name, Role role) {}

    public record RuleConfig(String field, RuleOp op, String value, String track) {}
    public record DocumentsConfig(String uploadStage, String verifyStage, List<DocRequirement> required) {}

    public record DocRequirement(String type, String label, Condition when) {}

    /** Optional condition: the document is required only when it matches. */
    public record Condition(String field, RuleOp op, String value) {}
}