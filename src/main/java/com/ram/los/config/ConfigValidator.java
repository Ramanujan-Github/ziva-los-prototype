package com.ram.los.config;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import com.ram.los.config.LosProperties.ApproverConfig;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.DocRequirement;
import com.ram.los.config.LosProperties.DocumentsConfig;
import com.ram.los.config.LosProperties.FieldDef;
import com.ram.los.config.LosProperties.FormDef;
import com.ram.los.config.LosProperties.IntegrationConfig;
import com.ram.los.config.LosProperties.ReasonCategory;
import com.ram.los.config.LosProperties.RuleConfig;
import com.ram.los.config.LosProperties.SectionDef;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.config.LosProperties.TrackStepDef;
import com.ram.los.enums.FieldType;
import com.ram.los.enums.IdentitySource;
import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.RuleOp;
import com.ram.los.service.CkycService;
import com.ram.los.service.FormEngine;
import com.ram.los.service.IntakeService;
import com.ram.los.service.IntegrationService;
import com.ram.los.service.RuleEngine;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class ConfigValidator implements InitializingBean {

    private final LosProperties props;
    private final IntegrationService integrations;
    private final CkycService ckyc;
    private final IntakeService intake;

    @Override
    public void afterPropertiesSet() {
        List<String> errors = new ArrayList<>();
        if (props.clients() == null || props.clients().isEmpty()) {
            errors.add("No clients configured under los.clients");
        } else {
            props.clients().forEach((name, cfg) -> validate(name, cfg, errors));
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Invalid clients.yml:\n - " + String.join("\n - ", errors));
        }
        log.info("Client config valid: {}", props.clients().keySet());
    }

    private void validate(String name, ClientConfig c, List<String> errors) {
        String p = "[" + name + "] ";

        // stages
        if (c.stages() == null || c.stages().size() < 2) {
            errors.add(p + "needs at least 2 stages");
            return;
        }
        Set<String> seen = new HashSet<>();
        List<String> order = new ArrayList<>();
        for (StageConfig s : c.stages()) {
            if (s.name() == null || s.name().isBlank()) errors.add(p + "a stage has no name");
            else if (!seen.add(s.name())) errors.add(p + "duplicate stage " + s.name());
            if (s.role() == null) errors.add(p + "stage " + s.name() + " has no role");
            order.add(s.name());
        }

        // track start and gate
        int ts = order.indexOf(c.trackStartStage());
        int gs = order.indexOf(c.gateStage());
        if (ts < 0) errors.add(p + "track-start-stage '" + c.trackStartStage() + "' is not a stage");
        if (gs < 0) errors.add(p + "gate-stage '" + c.gateStage() + "' is not a stage");
        if (ts >= 0 && gs >= 0 && gs <= ts) errors.add(p + "gate-stage must come after track-start-stage");

        // documents
        validateDocuments(p, c, order, errors);

        // tracks
        if (c.tracks() == null || c.tracks().isEmpty()) errors.add(p + "needs at least 1 track");
        else if (new HashSet<>(c.tracks()).size() != c.tracks().size()) errors.add(p + "duplicate tracks");

        // credit limits
        if (c.roi() <= 0 || c.roi() > 50) errors.add(p + "roi must be between 0 and 50");
        if (c.maxFoir() <= 0 || c.maxFoir() > 1) errors.add(p + "max-foir must be between 0 and 1");
        if (c.maxLtv() <= 0 || c.maxLtv() > 1) errors.add(p + "max-ltv must be between 0 and 1");

        // rules
        if (c.rules() != null) {
            for (RuleConfig r : c.rules()) {
                if (!RuleEngine.SUPPORTED_FIELDS.contains(r.field()))
                    errors.add(p + "rule field '" + r.field() + "' not supported " + RuleEngine.SUPPORTED_FIELDS);
                if (r.op() == null) errors.add(p + "rule on " + r.field() + " has no op");
                if (r.op() != null && r.op() != RuleOp.EQ) {
                    try { Double.parseDouble(r.value()); }
                    catch (Exception e) { errors.add(p + "rule on " + r.field() + " needs a numeric value"); }
                }
                if (r.track() == null || r.track().isBlank()) errors.add(p + "rule on " + r.field() + " has no track");
            }
        }

        // forms
        validateForms(p, c, errors);
        validateTrackFlows(p, c, errors);
        validateApprovals(p, c, errors);
        validateIntegrations(p, c, errors);
        validateReasons(p, c, errors);
        if (c.ckyc() != null && !ckyc.hasProvider(c.ckyc().provider()))
            errors.add(p + "ckyc: no provider called '" + c.ckyc().provider() + "'");
        validateQuickStart(p, c, errors);
        if (c.obligationsCheck() != null) {
            if (c.stages().stream().noneMatch(s -> s.name().equals(c.obligationsCheck().stage())))
                errors.add(p + "obligations-check: unknown stage '" + c.obligationsCheck().stage() + "'");
            if (c.obligationsCheck().cardDuePercent() < 1 || c.obligationsCheck().cardDuePercent() > 100)
                errors.add(p + "obligations-check: card-due-percent must be 1 to 100");
            if (!integrations.offers(c, IntegrationKind.BUREAU_PULL) || !integrations.offers(c, IntegrationKind.ACCOUNT_AGGREGATOR))
                errors.add(p + "obligations-check: needs the BUREAU_PULL and ACCOUNT_AGGREGATOR integrations");
        }

        if (c.riskCheck() != null) {
            var r = c.riskCheck();
            if (r.mediumDpd() < 1 || r.highDpd() <= r.mediumDpd())
                errors.add(p + "risk-check: high-dpd must be more than medium-dpd, and both positive");
            if (r.mediumMonths() < 1 || r.highMonths() < 1 || r.mediumBounces() < 1)
                errors.add(p + "risk-check: months and medium-bounces must be positive");
            if (r.goodScore() < 300 || r.goodScore() > 900) errors.add(p + "risk-check: good-score must be 300 to 900");
            if (!integrations.offers(c, IntegrationKind.BUREAU_PULL) || !integrations.offers(c, IntegrationKind.ACCOUNT_AGGREGATOR))
                errors.add(p + "risk-check: needs the BUREAU_PULL and ACCOUNT_AGGREGATOR integrations");
        }

        if (c.coApplicantCheck() != null) {
            var co = c.coApplicantCheck();
            if (c.stages().stream().noneMatch(s -> s.name().equals(co.stage())))
                errors.add(p + "co-applicant-check: unknown stage '" + co.stage() + "'");
            if (co.roles() == null || co.roles().isEmpty()) errors.add(p + "co-applicant-check: needs at least one role");
            FormDef def = c.forms() == null ? null : c.forms().get(co.form());
            boolean found = def != null && def.sections() != null && def.sections().stream()
                    .filter(s -> Boolean.TRUE.equals(s.repeat()) && s.key() != null && s.key().equals(co.section()) && s.fields() != null)
                    .anyMatch(s -> s.fields().stream().map(FieldDef::key).toList().containsAll(List.of("name", "pan")));
            if (!found) errors.add(p + "co-applicant-check: form '" + co.form() + "' needs a repeat section '"
                    + co.section() + "' with the fields name and pan");
            for (IntegrationKind k : List.of(IntegrationKind.PAN_VERIFY, IntegrationKind.BUREAU_PULL, IntegrationKind.ACCOUNT_AGGREGATOR))
                if (!integrations.offers(c, k)) errors.add(p + "co-applicant-check: needs the " + k + " integration");
        }

        // R3: time limits
        if (c.trackSlaDays() != null && c.trackSlaDays() <= 0) errors.add(p + "track-sla-days must be positive");
        if (c.trackFlows() != null)
            c.trackFlows().forEach((type, flow) -> {
                if (flow.slaDays() != null && flow.slaDays() <= 0)
                    errors.add(p + "track-flows." + type + ": sla-days must be positive");
            });
    }

    private void validateQuickStart(String p, ClientConfig c, List<String> errors) {
        if (c.quickStart() == null) return;
        String qp = p + "quick-start: ";
        List<IdentitySource> sources = c.quickStart().identitySources();
        if (sources == null || sources.isEmpty() || sources.get(sources.size() - 1) != IdentitySource.MANUAL) {
            errors.add(qp + "identity-sources must end with MANUAL");
            return;
        }
        if (new HashSet<>(sources).size() != sources.size()) errors.add(qp + "an identity source is listed twice");
        if (sources.contains(IdentitySource.CKYC) && c.ckyc() == null) errors.add(qp + "CKYC needs a ckyc block");
        for (IdentitySource s : sources)
            if (!intake.hasProvider(s, c.quickStart().provider()))
                errors.add(qp + "no " + s + " provider called '" + c.quickStart().provider() + "'");
        if (!integrations.offers(c, IntegrationKind.PAN_VERIFY)) errors.add(qp + "needs the PAN_VERIFY integration");
    }

    private void validateReasons(String p, ClientConfig c, List<String> errors) {
        if (c.sendBackReasons() == null) return;
        Set<String> codes = new HashSet<>();
        for (ReasonCategory r : c.sendBackReasons()) {
            if (r.code() == null || r.code().isBlank()) { errors.add(p + "a send-back reason has no code"); continue; }
            if (r.code().length() > 40) errors.add(p + "send-back reason " + r.code() + " is longer than 40 characters");
            if (!codes.add(r.code())) errors.add(p + "send-back reason " + r.code() + " is listed twice");
            if (r.label() == null || r.label().isBlank()) errors.add(p + "send-back reason " + r.code() + " has no label");
        }
    }

    private void validateIntegrations(String p, ClientConfig c, List<String> errors) {
        if (c.integrations() == null) return;
        List<String> order = c.stages().stream().map(StageConfig::name).toList();
        Set<IntegrationKind> seen = new HashSet<>();
        for (IntegrationConfig ic : c.integrations()) {
            String ip = p + "integration " + ic.kind() + ": ";
            if (ic.kind() == null) { errors.add(p + "an integration has no kind"); continue; }
            if (!seen.add(ic.kind())) errors.add(ip + "listed twice");
            if (ic.role() == null) errors.add(ip + "missing role");
            if (ic.provider() == null || !integrations.hasProvider(ic.kind(), ic.provider()))
                errors.add(ip + "no provider called '" + ic.provider() + "'");
            if (Boolean.TRUE.equals(ic.autoRun()) && ic.kind().needsConsent())
                errors.add(ip + "auto-run is not allowed: the customer must agree each time");
            int from = order.indexOf(ic.fromStage());
            if (from < 0) errors.add(ip + "from-stage '" + ic.fromStage() + "' is not a stage");
            if (ic.requiredBy() != null) {
                int req = order.indexOf(ic.requiredBy());
                if (req < 0) errors.add(ip + "required-by '" + ic.requiredBy() + "' is not a stage");
                else if (from >= 0 && req < from) errors.add(ip + "required-by comes before from-stage");
            }
        }
    }

    /** Reviews (maker-checker) and approval limits. */
    private void validateApprovals(String p, ClientConfig c, List<String> errors) {
        Map<String, FormDef> forms = c.forms() == null ? Map.of() : c.forms();
        Set<String> earlierForms = new HashSet<>();
        boolean needsApprovers = false;

        for (StageConfig s : c.stages()) {
            String sp = p + "stage " + s.name() + ": ";
            // approving a loan and releasing the money always take a person
            if (Boolean.TRUE.equals(s.autoMove())
                    && (s.reviews() != null || c.stages().indexOf(s) >= c.stages().size() - 2))
                errors.add(sp + "auto-move is not allowed on an approval stage or the last two stages");
            if ((s.reviews() != null || s.limitField() != null) && s.form() == null)
                errors.add(sp + "reviews / limit-field need a form on the stage");

            if (s.reviews() != null && !earlierForms.contains(s.reviews()))
                errors.add(sp + "reviews '" + s.reviews() + "' is not the form of an earlier stage");

            if (s.limitField() != null && s.form() != null && forms.containsKey(s.form())) {
                needsApprovers = true;
                boolean ok = forms.get(s.form()).sections().stream()
                        .filter(sec -> !Boolean.TRUE.equals(sec.repeat()) && sec.fields() != null)
                        .flatMap(sec -> sec.fields().stream())
                        .anyMatch(f -> s.limitField().equals(f.key()) && f.type() == FieldType.MONEY
                                && Boolean.TRUE.equals(f.required()));
                if (!ok) errors.add(sp + "limit-field '" + s.limitField() + "' must be a required MONEY field of its form");
            }
            if (s.form() != null) earlierForms.add(s.form());
        }

        if (c.approvers() != null) {
            Set<String> users = new HashSet<>();
            for (ApproverConfig a : c.approvers()) {
                if (a.user() == null || a.user().isBlank()) errors.add(p + "an approver has no user");
                else if (!users.add(a.user())) errors.add(p + "approver " + a.user() + " is listed twice");
                if (a.limit() == null || a.limit().signum() <= 0) errors.add(p + "approver " + a.user() + " needs a positive limit");
            }
        }
        if (needsApprovers && (c.approvers() == null || c.approvers().isEmpty()))
            errors.add(p + "a stage has a limit-field but no approvers are configured");
    }

    private void validateTrackFlows(String p, ClientConfig c, List<String> errors) {
        if (c.trackFlows() == null || c.trackFlows().isEmpty()) return;
        Map<String, FormDef> forms = c.forms() == null ? Map.of() : c.forms();

        Set<String> trackTypes = new HashSet<>(c.tracks() == null ? List.of() : c.tracks());
        if (c.rules() != null) c.rules().forEach(r -> trackTypes.add(r.track()));
        Set<String> stageForms = new HashSet<>();
        c.stages().forEach(s -> { if (s.form() != null) stageForms.add(s.form()); });
        Set<String> usedByTracks = new HashSet<>();

        c.trackFlows().forEach((type, flow) -> {
            String tp = p + "track-flows." + type + ": ";
            if (!trackTypes.contains(type)) errors.add(tp + "not a configured track or rule-triggered track");
            if (flow.steps() == null || flow.steps().isEmpty()) { errors.add(tp + "no steps"); return; }

            Set<String> keys = new HashSet<>();
            for (int i = 0; i < flow.steps().size(); i++) {
                TrackStepDef st = flow.steps().get(i);
                boolean last = i == flow.steps().size() - 1;
                String sp = tp + "step " + (st.key() == null ? "#" + (i + 1) : st.key()) + ": ";

                if (st.key() == null || st.key().isBlank()) errors.add(sp + "missing key");
                else if (!keys.add(st.key())) errors.add(sp + "duplicate key");
                if (st.role() == null) errors.add(sp + "missing role");

                FormDef def = forms.get(st.form());
                if (def == null) { errors.add(sp + "unknown form '" + st.form() + "'"); continue; }
                if (stageForms.contains(st.form())) errors.add(sp + "form '" + st.form() + "' is already used by a stage");
                if (!usedByTracks.add(st.form())) errors.add(sp + "form '" + st.form() + "' is used by more than one step");

                boolean hasBind = def.sections().stream().filter(sec -> sec.fields() != null)
                        .flatMap(sec -> sec.fields().stream()).anyMatch(f -> f.bind() != null);
                if (hasBind && !last) errors.add(sp + "only the last step's form may bind to the application");

                if (!last) {
                    if (st.decisionField() != null) errors.add(sp + "only the last step has a decision-field");
                    continue;
                }
                if (st.decisionField() == null) { errors.add(sp + "the last step needs a decision-field"); continue; }
                FieldDef decision = def.sections().stream()
                        .filter(sec -> !Boolean.TRUE.equals(sec.repeat()) && sec.showIf() == null && sec.fields() != null)
                        .flatMap(sec -> sec.fields().stream())
                        .filter(f -> st.decisionField().equals(f.key())).findFirst().orElse(null);
                if (decision == null || decision.type() != FieldType.SELECT || !Boolean.TRUE.equals(decision.required())) {
                    errors.add(sp + "decision-field '" + st.decisionField() + "' must be a required SELECT that is always shown");
                    continue;
                }
                if (st.clearValues() == null || st.clearValues().isEmpty())
                    errors.add(sp + "clear-values is empty");
                else if (!decision.options().containsAll(st.clearValues()))
                    errors.add(sp + "clear-values must be options of " + st.decisionField());
            }
        });
    }

    private void validateDocuments(String p, ClientConfig c, List<String> order, List<String> errors) {
        DocumentsConfig d = c.documents();
        if (d == null) return;

        int us = order.indexOf(d.uploadStage());
        int cs = order.indexOf(d.collectStageOrUpload());
        int vs = order.indexOf(d.verifyStage());
        if (us < 0) errors.add(p + "documents.upload-stage '" + d.uploadStage() + "' is not a stage");
        if (cs < 0) errors.add(p + "documents.collect-stage '" + d.collectStageOrUpload() + "' is not a stage");
        if (vs < 0) errors.add(p + "documents.verify-stage '" + d.verifyStage() + "' is not a stage");
        if (us >= 0 && cs >= 0 && cs < us) errors.add(p + "documents.collect-stage must not come before upload-stage");
        if (cs >= 0 && vs >= 0 && vs <= cs) errors.add(p + "documents.verify-stage must come after collect-stage");

        if (d.required() == null || d.required().isEmpty()) {
            errors.add(p + "documents.required is empty");
            return;
        }
        Set<String> docTypes = new HashSet<>();
        for (DocRequirement r : d.required()) {
            if (r.type() == null || r.type().isBlank()) { errors.add(p + "a document has no type"); continue; }
            if (!docTypes.add(r.type())) errors.add(p + "duplicate document " + r.type());
            if (r.label() == null || r.label().isBlank()) errors.add(p + "document " + r.type() + " has no label");
            if (r.when() != null) {
                if (!RuleEngine.SUPPORTED_FIELDS.contains(r.when().field()))
                    errors.add(p + "document " + r.type() + ": condition field '" + r.when().field() + "' not supported");
                if (r.when().op() == null)
                    errors.add(p + "document " + r.type() + ": condition has no op");
            }
        }
    }

    private void validateForms(String p, ClientConfig c, List<String> errors) {
        Map<String, FormDef> forms = c.forms() == null ? Map.of() : c.forms();

        for (StageConfig s : c.stages())
            if (s.form() != null && !forms.containsKey(s.form()))
                errors.add(p + "stage " + s.name() + " uses unknown form '" + s.form() + "'");

        forms.forEach((formKey, def) -> {
            String fp = p + "form " + formKey + ": ";
            if (def.title() == null || def.title().isBlank()) errors.add(fp + "missing title");
            if (def.sections() == null || def.sections().isEmpty()) { errors.add(fp + "no sections"); return; }

            Set<String> topKeys = new HashSet<>();
            for (SectionDef sec : def.sections()) {
                boolean repeat = Boolean.TRUE.equals(sec.repeat());
                if (sec.fields() == null || sec.fields().isEmpty()) {
                    errors.add(fp + "section '" + sec.title() + "' has no fields");
                    continue;
                }
                if (repeat) {
                    if (sec.key() == null || sec.key().isBlank()) errors.add(fp + "repeat section '" + sec.title() + "' needs a key");
                    else if (!topKeys.add(sec.key())) errors.add(fp + "duplicate key " + sec.key());
                    if (sec.minItems() != null && sec.maxItems() != null && sec.minItems() > sec.maxItems())
                        errors.add(fp + "section " + sec.key() + " has minItems > maxItems");
                }
                Set<String> itemKeys = new HashSet<>();
                for (FieldDef f : sec.fields()) {
                    if (f.key() == null || f.key().isBlank()) { errors.add(fp + "a field has no key"); continue; }
                    boolean unique = repeat ? itemKeys.add(f.key()) : topKeys.add(f.key());
                    if (!unique) errors.add(fp + "duplicate field " + f.key());
                    if (f.type() == null) errors.add(fp + "field " + f.key() + " has no type");
                    if (f.label() == null || f.label().isBlank()) errors.add(fp + "field " + f.key() + " has no label");
                    if (f.type() == FieldType.SELECT && (f.options() == null || f.options().isEmpty()))
                        errors.add(fp + "select " + f.key() + " has no options");
                    if (f.type() == FieldType.SELECT && f.requiredValue() != null && f.options() != null
                            && !f.options().contains(f.requiredValue()))
                        errors.add(fp + "field " + f.key() + ": requiredValue is not one of its options");
                    if (f.bind() != null) {
                        if (repeat) errors.add(fp + "field " + f.key() + ": bind is not allowed inside a repeat section");
                        else if (!FormEngine.BINDABLE.contains(f.bind()))
                            errors.add(fp + "field " + f.key() + ": cannot bind to '" + f.bind() + "'");
                    }
                    if (f.prefill() != null && !validPrefill(f.prefill(), forms.keySet()))
                        errors.add(fp + "field " + f.key() + ": bad prefill '" + f.prefill() + "'");
                    if (f.lockedFrom() != null && (repeat || !validPrefill(f.lockedFrom(), forms.keySet())))
                        errors.add(fp + "field " + f.key() + ": bad lockedFrom '" + f.lockedFrom() + "'");
                    if (f.pattern() != null) {
                        try { Pattern.compile(f.pattern()); }
                        catch (PatternSyntaxException e) { errors.add(fp + "field " + f.key() + ": invalid pattern"); }
                    }
                }
            }
        });
    }

    private boolean validPrefill(String expr, Set<String> formKeys) {
        int dot = expr.indexOf('.');
        if (dot <= 0) return false;
        String source = expr.substring(0, dot);
        String field = expr.substring(dot + 1);
        if (source.equals("app")) return FormEngine.BINDABLE.contains(field);
        if (source.equals("calc")) return FormEngine.CALC_FIELDS.contains(field);
        if (source.equals("obligations")) return true;                  // obligations check
        if (source.equals("kyc")) return true;                          // identity details
        if (IntegrationKind.bySource(source) != null) return true;     // integration result fields
        return formKeys.contains(source);
    }
}