package com.ram.los.config;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.ram.los.enums.FieldType;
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
            DocumentsConfig documents,
            List<Role> creditVisibleTo,
            Map<String, FormDef> forms) {

        /** Who can see FOIR, LTV and eligibility. Defaults to CREDIT and OPS if not configured. */
        public boolean creditVisibleTo(Role role) {
            List<Role> allowed = creditVisibleTo == null ? List.of(Role.CREDIT, Role.OPS) : creditVisibleTo;
            return allowed.contains(role);
        }
    }

    /** A workflow stage. 'form' (optional) must be submitted before the file can leave the stage. */
    public record StageConfig(String name, Role role, String form) {}

    public record RuleConfig(String field, RuleOp op, String value, String track) {}

    /** Uploads are open from uploadStage through collectStage; the file can't leave collectStage until all are uploaded. */
    public record DocumentsConfig(String uploadStage, String collectStage, String verifyStage, List<DocRequirement> required) {
        public String collectStageOrUpload() {
            return collectStage != null ? collectStage : uploadStage;
        }
    }

    public record DocRequirement(String type, String label, Condition when) {}

    /** A simple condition, used by document requirements and form show-if rules. */
    public record Condition(String field, RuleOp op, String value) {}

    // ---------- forms ----------

    public record FormDef(String title, List<SectionDef> sections) {}

    /** A group of fields. With repeat: true it becomes a list (e.g. co-applicants) stored under 'key'. */
    public record SectionDef(
            String key,
            String title,
            Boolean repeat,
            Integer minItems,
            Integer maxItems,
            Condition showIf,
            List<FieldDef> fields) {}

    public record FieldDef(
            String key,
            String label,
            FieldType type,
            Boolean required,
            List<String> options,      // SELECT only
            BigDecimal min,            // NUMBER / MONEY
            BigDecimal max,
            String pattern,            // regex the value must match
            String requiredValue,      // e.g. PAID, or true for a declaration
            String example,            // placeholder hint
            String help,
            String bind,               // writes back to an application field (enter once)
            String prefill,            // app.<field> or <formKey>.<fieldKey>
            Condition showIf,
            Boolean readonly) {}
}