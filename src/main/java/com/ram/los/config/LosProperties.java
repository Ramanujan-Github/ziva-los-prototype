package com.ram.los.config;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.ram.los.enums.FieldType;
import com.ram.los.enums.IdentitySource;
import com.ram.los.enums.IntegrationKind;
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
            Map<String, FormDef> forms,
            Map<String, TrackFlowDef> trackFlows,
            List<ApproverConfig> approvers,
            List<IntegrationConfig> integrations,
            List<ReasonCategory> sendBackReasons,
            Integer trackSlaDays,
            CkycConfig ckyc,
            QuickStartConfig quickStart,
            ObligationsConfig obligationsCheck,
            RiskConfig riskCheck,
            CoApplicantConfig coApplicantCheck) {

        /** Days a track may stay open before it is overdue (R3): its own, else the client default. */
        public Integer slaFor(String trackType) {
            TrackFlowDef flow = flowFor(trackType);
            return flow != null && flow.slaDays() != null ? flow.slaDays() : trackSlaDays;
        }

        /** The most this user may sanction, or null if they are not an approver. */
        public BigDecimal approvalLimit(String username) {
            if (approvers == null) return null;
            return approvers.stream().filter(a -> a.user().equals(username))
                    .map(ApproverConfig::limit).findFirst().orElse(null);
        }

        /** The step-by-step process of a track type, or null if it is cleared by hand. */
        public TrackFlowDef flowFor(String trackType) {
            return trackFlows == null ? null : trackFlows.get(trackType);
        }

        /** Who can see FOIR, LTV and eligibility. Defaults to CREDIT and OPS if not configured. */
        public boolean creditVisibleTo(Role role) {
            List<Role> allowed = creditVisibleTo == null ? List.of(Role.CREDIT, Role.OPS) : creditVisibleTo;
            return allowed.contains(role);
        }
    }

    /**
     * A workflow stage. 'form' (optional) must be submitted before the file can leave the stage.
     * 'reviews' names an earlier stage's form this stage checks: its author can't act here
     * (maker-checker), and values that changed since it was submitted are shown.
     * 'limitField' is a money field of this stage's form that must be within the user's approval limit.
     */
    public record StageConfig(String name, Role role, String form, String reviews, String limitField,
                              Boolean autoMove) {}      // leaves the stage by itself once it is complete

    /**
     * A send-back reason category (R7). 'keywords' let old free-text remarks be sorted
     * into categories for the report, and suggest a category while typing.
     */
    public record ReasonCategory(String code, String label, List<String> keywords) {}

    /** Lead entry from CKYC. Without it, a client's leads are entered by hand only. */
    public record CkycConfig(String provider) {}

    /**
     * Compares declared, reported and paid obligations. Unexplained payments must be settled
     * before 'stage' is completed. A card with no EMI on the report counts 'cardDuePercent' of its balance.
     */
    public record ObligationsConfig(String stage, int cardDuePercent) {}

    /**
     * Checks co-applicants like the applicant. They are the items of 'section' (with 'name' and 'pan') in 'form',
     * one of 'roles' runs the checks, and 'stage' can't be completed without them.
     */
    public record CoApplicantConfig(String form, String section, String stage, List<Role> roles) {}

    /**
     * Cut-offs for the customer's risk category. An NPA, write-off, legal case or seizure is always high risk.
     * Otherwise 'highDpd' days late within 'highMonths' is high, 'mediumDpd' within 'mediumMonths' is medium,
     * and so is a score below 'goodScore' or 'mediumBounces' bounced EMIs.
     */
    public record RiskConfig(int highDpd, int highMonths, int mediumDpd, int mediumMonths, int goodScore, int mediumBounces) {}

    /**
     * Lead entry from PAN, mobile and loan amount. 'identitySources' are tried in this order,
     * ending with MANUAL. 'provider' supplies DigiLocker and the Aadhaar QR reader.
     */
    public record QuickStartConfig(String provider, List<IdentitySource> identitySources) {}

    /** Someone who can approve loans, and up to how much. */
    public record ApproverConfig(String user, BigDecimal limit) {}

    /**
     * An outside service a client uses. Who may run it, from which stage, and (optionally)
     * the stage that can't be left until it has passed. 'provider' picks the implementation,
     * e.g. "mock" now, a real vendor later.
     */
    public record IntegrationConfig(IntegrationKind kind, String provider, String fromStage, Role role,
                                    String requiredBy,
                                    Boolean autoRun) {}  // run by the autopilot once the form is submitted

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

        // ---------- track flows ----------

    /** A track worked through steps (e.g. Trigger -> Report -> Approval), each with a role and a form. */
    public record TrackFlowDef(String title, List<TrackStepDef> steps, Integer slaDays) {}

    /**
     * One step of a track. The last step decides the outcome: the value of its
     * decisionField clears the track if it is in clearValues, otherwise the track fails.
     */
    public record TrackStepDef(
            String key,
            String title,
            Role role,
            String form,
            String decisionField,
            List<String> clearValues) {}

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
            Boolean readonly,
            String lockedFrom) {       // like prefill, but read-only whenever the source has a value

        /** This field as read-only, always showing 'source'. */
        public FieldDef locked(String source) {
            return new FieldDef(key, label, type, required, options, min, max, pattern, requiredValue,
                    example, "Verified, can't be edited", bind, source, showIf, true, lockedFrom);
        }
    }
}