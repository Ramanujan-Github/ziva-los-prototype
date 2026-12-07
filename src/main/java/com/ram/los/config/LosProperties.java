package com.ram.los.config;

import com.ram.los.enums.Role;
import com.ram.los.enums.RuleOp;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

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
            DocumentsConfig documents,
            List<Role> creditVisibleTo) {

        /** Who can see FOIR, LTV and eligibility. Defaults to CREDIT and OPS if not configured. */
        public boolean creditVisibleTo(Role role) {
            List<Role> allowed = creditVisibleTo == null ? List.of(Role.CREDIT, Role.OPS) : creditVisibleTo;
            return allowed.contains(role);
        }
    }

    public record StageConfig(String name, Role role) {}

    public record RuleConfig(String field, RuleOp op, String value, String track) {}

    public record DocumentsConfig(String uploadStage, String verifyStage, List<DocRequirement> required) {}

    public record DocRequirement(String type, String label, Condition when) {}

    /** Optional condition: the document is required only when it matches. */
    public record Condition(String field, RuleOp op, String value) {}
}