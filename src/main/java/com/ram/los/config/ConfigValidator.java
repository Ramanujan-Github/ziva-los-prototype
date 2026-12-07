package com.ram.los.config;

import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.RuleConfig;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.enums.RuleOp;
import com.ram.los.service.RuleEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import java.util.*;

@Slf4j
@Component
@RequiredArgsConstructor
public class ConfigValidator implements InitializingBean {

    private final LosProperties props;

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
        LosProperties.DocumentsConfig d = c.documents();
        if (d != null) {
            int us = order.indexOf(d.uploadStage());
            int vs = order.indexOf(d.verifyStage());
            if (us < 0) errors.add(p + "documents.upload-stage '" + d.uploadStage() + "' is not a stage");
            if (vs < 0) errors.add(p + "documents.verify-stage '" + d.verifyStage() + "' is not a stage");
            if (us >= 0 && vs >= 0 && vs <= us) errors.add(p + "documents.verify-stage must come after upload-stage");
            if (d.required() == null || d.required().isEmpty()) {
                errors.add(p + "documents.required is empty");
            } else {
                Set<String> docTypes = new HashSet<>();
                for (LosProperties.DocRequirement r : d.required()) {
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
        }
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
    }
}