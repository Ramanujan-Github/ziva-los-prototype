package com.ram.los.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.CoApplicantConfig;
import com.ram.los.dto.CoApplicantFinding;
import com.ram.los.dto.CoApplicantView;
import com.ram.los.dto.CoApplicantView.Status;
import com.ram.los.dto.RiskView;
import com.ram.los.entity.Application;
import com.ram.los.entity.CoApplicantCheck;
import com.ram.los.entity.StageHistory;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.ConsentPurpose;
import com.ram.los.enums.FormStatus;
import com.ram.los.enums.HistoryAction;
import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;
import com.ram.los.exception.BadRequestException;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.integration.IntegrationContext;
import com.ram.los.integration.IntegrationResult;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.CoApplicantCheckRepository;
import com.ram.los.repository.FormSubmissionRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.ObligationMatcher.Line;
import com.ram.los.service.ObligationMatcher.Seen;

import lombok.RequiredArgsConstructor;

/**
 * Checks co-applicants the way the applicant is checked, so a bad record can't hide behind another name.
 * They come from a form's list. A result counts only for the PAN and name it was fetched for.
 */
@Service
@RequiredArgsConstructor
public class CoApplicantService {

    private static final List<ConsentPurpose> PURPOSES =
            List.of(ConsentPurpose.IDENTITY, ConsentPurpose.CREDIT_REPORT, ConsentPurpose.BANK_STATEMENTS);

    private final ApplicationRepository appRepo;
    private final FormSubmissionRepository formRepo;
    private final CoApplicantCheckRepository checkRepo;
    private final StageHistoryRepository historyRepo;
    private final IntegrationService integrations;
    private final ConsentService consents;
    private final FormEngine engine;
    private final LosProperties props;

    private record Person(String name, String relationship, String pan) {}

    // ================= queries =================

    @Transactional(readOnly = true)
    public List<CoApplicantView> list(Long appId, CurrentUser user) {
        Application app = scoped(appId, user);
        return views(app, config(app), user);
    }

    private List<CoApplicantView> views(Application app, ClientConfig cfg, CurrentUser user) {
        if (cfg.coApplicantCheck() == null) return List.of();
        boolean canRun = app.getStatus() == AppStatus.ACTIVE && cfg.coApplicantCheck().roles().contains(user.role());
        List<CoApplicantCheck> checks = checkRepo.findByApplicationIdOrderByIdDesc(app.getId());
        return people(app, cfg.coApplicantCheck()).stream().map(p -> {
            CoApplicantCheck c = latest(checks, p).orElse(null);
            Status status = c == null ? Status.NOT_CHECKED : c.getPassed() ? Status.CHECKED : Status.FAILED;
            return new CoApplicantView(p.name(), p.relationship(), p.pan(), status, c == null ? null : c.getNote(),
                    c == null ? null : c.getCheckedBy(), c == null ? null : c.getCheckedAt(), canRun,
                    canRun && !consents.validFor(ref(app, p), PURPOSES));
        }).toList();
    }

    /** What was found about each co-applicant. For credit only: the caller checks that. */
    public List<CoApplicantFinding> findings(Application app) {
        ClientConfig cfg = config(app);
        if (cfg.coApplicantCheck() == null) return List.of();
        List<CoApplicantCheck> checks = checkRepo.findByApplicationIdOrderByIdDesc(app.getId());
        return people(app, cfg.coApplicantCheck()).stream()
                .map(p -> finding(p, latest(checks, p).filter(CoApplicantCheck::getPassed).orElse(null), cfg)).toList();
    }

    private CoApplicantFinding finding(Person p, CoApplicantCheck c, ClientConfig cfg) {
        if (c == null) return new CoApplicantFinding(p.name(), p.relationship(), false, null, null, null, List.of());
        Map<String, Object> all = engine.read(c.getResults());
        Map<String, Object> report = map(all, "report"), bank = map(all, "bank"), own = map(all, "own");
        RiskView risk = cfg.riskCheck() == null ? null
                : RiskAssessor.assess(report, bank, own, integrations.offers(cfg, IntegrationKind.LOAN_RECORDS), cfg.riskCheck());

        // a loan EMI in the statements counts even if the report doesn't show it; other payments are a question
        List<Line> lines = ObligationService.lines(report, bank, cfg);
        BigDecimal emis = lines.stream().filter(l -> l.seen() != Seen.BANK_ONLY || "LOAN_EMI".equals(l.type()))
                .map(Line::monthly).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<String> unexplained = lines.stream().filter(l -> l.seen() == Seen.BANK_ONLY)
                .map(l -> l.name() + " ₹" + l.monthly().toPlainString()).toList();
        return new CoApplicantFinding(p.name(), p.relationship(), true, risk,
                FormEngine.toNumber(bank.get("avgMonthlyCredit")), emis, unexplained);
    }

    // ================= the check =================

    @Transactional
    public List<CoApplicantView> check(Long appId, String pan, boolean consent, CurrentUser user) {
        Application app = scoped(appId, user);
        ClientConfig cfg = config(app);
        CoApplicantConfig co = cfg.coApplicantCheck();
        if (co == null) throw new NotFoundException("Co-applicant checks are not set up for this client");
        if (!co.roles().contains(user.role()))
            throw new ForbiddenActionException("Co-applicants are checked by " + co.roles());
        if (app.getStatus() != AppStatus.ACTIVE) throw new WorkflowException("Application is " + app.getStatus());

        Person p = people(app, co).stream().filter(x -> x.pan().equals(pan)).findFirst()
                .orElseThrow(() -> new NotFoundException("No co-applicant with this PAN on the submitted form"));
        Object main = formRepo.findByApplicationIdAndFormKey(appId, "lead")
                .map(f -> engine.read(f.getData()).get("pan")).orElse(null);
        if (pan.equals(main)) throw new BadRequestException("The co-applicant has the same PAN as the applicant. Correct it first");
        consents.requireFor(app, ref(app, p), p.name(), PURPOSES, consent, user);

        IntegrationContext ctx = context(app, p);
        Map<String, Object> results = new LinkedHashMap<>();
        IntegrationResult r = integrations.check(cfg, IntegrationKind.PAN_VERIFY, ctx);
        if (passed(r)) r = fetch(cfg, IntegrationKind.BUREAU_PULL, ctx, "report", results);
        if (passed(r)) r = fetch(cfg, IntegrationKind.ACCOUNT_AGGREGATOR, ctx, "bank", results);
        if (passed(r) && integrations.offers(cfg, IntegrationKind.LOAN_RECORDS))
            r = fetch(cfg, IntegrationKind.LOAN_RECORDS, ctx, "own", results);

        CoApplicantCheck c = new CoApplicantCheck();
        c.setApplicationId(appId);
        c.setPan(p.pan());
        c.setName(p.name());
        c.setPassed(passed(r));
        c.setNote(passed(r) ? null : r.summary());
        c.setResults(engine.write(results));
        c.setCheckedBy(user.actor());
        c.setCheckedAt(LocalDateTime.now());
        checkRepo.save(c);

        // everyone can read the audit trail, so it says that they were checked, not what was found
        history(app, "Co-applicant " + p.name() + (passed(r) ? " checked: PAN, credit report, bank statements and own loan records"
                : ": " + r.summary()), user);
        return views(app, cfg, user);
    }

    private IntegrationResult fetch(ClientConfig cfg, IntegrationKind kind, IntegrationContext ctx, String key,
                                    Map<String, Object> results) {
        IntegrationResult r = integrations.check(cfg, kind, ctx);
        if (passed(r)) results.put(key, r.response());
        return r;
    }

    // ================= gate (called by the workflow) =================

    /** The CAM can't be completed until every co-applicant was checked. */
    public void checkBeforeLeaving(Application app, String stage) {
        ClientConfig cfg = config(app);
        if (cfg.coApplicantCheck() == null || !stage.equals(cfg.coApplicantCheck().stage())) return;
        List<CoApplicantCheck> checks = checkRepo.findByApplicationIdOrderByIdDesc(app.getId());
        List<String> open = new ArrayList<>();
        for (Person p : people(app, cfg.coApplicantCheck()))
            if (latest(checks, p).filter(CoApplicantCheck::getPassed).isEmpty()) open.add(p.name());
        if (!open.isEmpty()) throw new WorkflowException("Check the co-applicant first: " + String.join(", ", open));
    }

    // ================= helpers =================

    /** The co-applicants on the submitted form. */
    private List<Person> people(Application app, CoApplicantConfig co) {
        Object list = formRepo.findByApplicationIdAndFormKey(app.getId(), co.form())
                .filter(f -> f.getStatus() == FormStatus.SUBMITTED)
                .map(f -> engine.read(f.getData()).get(co.section())).orElse(null);
        List<Person> out = new ArrayList<>();
        if (list instanceof List<?> items)
            for (Object o : items)
                if (o instanceof Map<?, ?> m && m.get("pan") != null && m.get("name") != null)
                    out.add(new Person(m.get("name").toString().trim(),
                            m.get("relationship") == null ? null : m.get("relationship").toString(), m.get("pan").toString()));
        return out;
    }

    private static Optional<CoApplicantCheck> latest(List<CoApplicantCheck> newestFirst, Person p) {
        return newestFirst.stream().filter(c -> c.getPan().equals(p.pan()) && c.getName().equals(p.name())).findFirst();
    }

    private static boolean passed(IntegrationResult r) {
        return r.status() == IntegrationStatus.SUCCESS;
    }

    private static String ref(Application app, Person p) {
        return "co:" + app.getId() + ":" + p.pan();
    }

    private static IntegrationContext context(Application app, Person p) {
        Application person = new Application();
        person.setClientId(app.getClientId());
        person.setApplicantName(p.name());
        return new IntegrationContext(person, Map.of("lead", Map.of("pan", p.pan())));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Map<String, Object> all, String key) {
        return (Map<String, Object>) all.get(key);
    }

    private Application scoped(Long appId, CurrentUser user) {
        return appRepo.findById(appId).filter(a -> a.getClientId().equals(user.clientId()))
                .orElseThrow(() -> new NotFoundException("Application " + appId + " not found"));
    }

    private ClientConfig config(Application app) {
        return props.clients().get(app.getClientId().toLowerCase());
    }

    private void history(Application app, String reason, CurrentUser user) {
        StageHistory h = new StageHistory();
        h.setApplicationId(app.getId());
        h.setToStage(app.getCurrentStage());
        h.setAction(HistoryAction.INTEGRATION_CALL);
        h.setReason(reason.length() > 500 ? reason.substring(0, 500) : reason);
        h.setActedBy(user.actor());
        h.setActedAt(LocalDateTime.now());
        historyRepo.save(h);
    }
}
