package com.ram.los.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.dto.ObligationDecisionRequest;
import com.ram.los.dto.ObligationsView;
import com.ram.los.dto.ObligationsView.Item;
import com.ram.los.entity.Application;
import com.ram.los.entity.ObligationDecision;
import com.ram.los.entity.StageHistory;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.HistoryAction;
import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.Role;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.ObligationDecisionRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.ObligationMatcher.Line;
import com.ram.los.service.ObligationMatcher.Seen;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Finds obligations a customer didn't mention. Loans on the credit report are counted unless an
 * officer says otherwise. A regular payment that is only in the bank statements is a question for
 * the customer: it may be a loan, or it may be rent, so a person decides, with the explanation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ObligationService {

    /** Starts the message that holds a stage back. The rest names the payments. */
    static final String QUESTION = "Ask the customer about regular payments that are not on the credit report";

    private final ApplicationRepository appRepo;
    private final ObligationDecisionRepository decisionRepo;
    private final StageHistoryRepository historyRepo;
    private final IntegrationService integrations;
    private final LosProperties props;

    // ================= queries =================

    @Transactional(readOnly = true)
    public ObligationsView view(Long appId, CurrentUser user) {
        Application app = scoped(appId, user);
        ClientConfig cfg = config(app);
        if (!cfg.creditVisibleTo(user.role()))
            throw new ForbiddenActionException("The obligations check is not visible to " + user.role());
        if (cfg.obligationsCheck() == null) throw new NotFoundException("The obligations check is not set up for this client");
        return assess(app, cfg, user.role());
    }

    /** The comparison, for forms and the 360 view. Null if the client doesn't use it. */
    public ObligationsView assess(Application app) {
        ClientConfig cfg = config(app);
        return cfg.obligationsCheck() == null ? null : assess(app, cfg, null);
    }

    private ObligationsView assess(Application app, ClientConfig cfg, Role role) {
        Map<IntegrationKind, Map<String, Object>> results = integrations.latestResults(app.getId());
        Map<String, Object> report = results.get(IntegrationKind.BUREAU_PULL);
        Map<String, Object> bank = results.get(IntegrationKind.ACCOUNT_AGGREGATOR);
        // statements fetched before this check existed have no list of regular payments
        boolean bankFetched = bank != null && bank.get("regularDebits") != null;

        Map<String, ObligationDecision> decisions = decisionRepo.findByApplicationId(app.getId()).stream()
                .collect(Collectors.toMap(ObligationDecision::getLineKey, Function.identity()));

        List<Item> items = lines(report, bank, cfg).stream().map(l -> {
            ObligationDecision d = decisions.get(l.key());
            Boolean counted = d != null ? d.getCounted() : l.seen() == Seen.BANK_ONLY ? null : Boolean.TRUE;
            return new Item(l.key(), l.name(), l.type(), l.pending(), l.monthly(), l.basis(), l.daysOverdue(),
                    l.seen(), counted, d == null ? null : d.getExplanation(),
                    d == null ? null : d.getDecidedBy(), d == null ? null : d.getDecidedAt());
        }).toList();

        BigDecimal supported = sum(items, i -> Boolean.TRUE.equals(i.counted()));
        BigDecimal declared = app.getDeclaredEmi();
        BigDecimal counted = declared != null && declared.compareTo(supported) > 0 ? declared : supported;
        int open = (int) items.stream().filter(i -> i.counted() == null).count();

        return new ObligationsView(report != null, bankFetched, declared,
                sum(items, i -> i.seen() != Seen.BANK_ONLY), bankFetched ? sum(items, i -> i.seen() != Seen.REPORT_ONLY) : null,
                counted, open, open(app, cfg) && role == stage(cfg).role(), items);
    }

    /** The comparison on raw results, e.g. in a quick start before there is an application. */
    public static List<Line> lines(Map<String, Object> report, Map<String, Object> bank, ClientConfig cfg) {
        if (cfg.obligationsCheck() == null) return List.of();
        return ObligationMatcher.compare(list(report, "accounts"), list(bank, "regularDebits"),
                cfg.obligationsCheck().cardDuePercent());
    }

    /** Values forms can use as obligations.<name>. */
    public Map<String, Object> prefillFor(Application app) {
        ObligationsView v = assess(app);
        Map<String, Object> out = new HashMap<>();
        if (v == null || !v.reportFetched()) return out;
        out.put("declared", v.declared());
        out.put("onReport", v.onReport());
        out.put("inBank", v.inBank());
        out.put("counted", v.counted());
        out.put("openQuestions", v.openQuestions());
        out.put("summary", v.items().isEmpty() ? "None found" : v.items().stream()
                .map(i -> i.name() + " ₹" + i.monthly().toPlainString() + "/m"
                        + (i.counted() == null ? " (to be explained)" : i.counted() ? "" : " (not counted: " + i.explanation() + ")"))
                .collect(Collectors.joining("; ")));
        return out;
    }

    // ================= commands =================

    @Transactional
    public ObligationsView decide(Long appId, ObligationDecisionRequest req, CurrentUser user) {
        Application app = scoped(appId, user);
        ClientConfig cfg = config(app);
        if (cfg.obligationsCheck() == null) throw new NotFoundException("The obligations check is not set up for this client");
        if (stage(cfg).role() != user.role())
            throw new ForbiddenActionException("The obligations check is handled by " + stage(cfg).role());
        if (!open(app, cfg)) throw new WorkflowException("The obligations check is closed for this file");

        Item item = assess(app, cfg, user.role()).items().stream().filter(i -> i.key().equals(req.key())).findFirst()
                .orElseThrow(() -> new NotFoundException("No such payment on this file"));

        ObligationDecision d = decisionRepo.findByApplicationId(appId).stream()
                .filter(x -> x.getLineKey().equals(req.key())).findFirst().orElseGet(ObligationDecision::new);
        d.setApplicationId(appId);
        d.setLineKey(req.key());
        d.setCounted(req.counted());
        d.setExplanation(req.explanation().trim());
        d.setDecidedBy(user.actor());
        d.setDecidedAt(LocalDateTime.now());
        decisionRepo.save(d);

        record(app, item.name() + " ₹" + item.monthly().toPlainString() + "/month "
                + (req.counted() ? "counted" : "not counted") + ": " + d.getExplanation(), user);
        sync(app, cfg, user);
        return assess(app, cfg, user.role());
    }

    /**
     * Brings the EMI figure used for FOIR up to date after a check ran or a form changed it.
     * Does nothing until the credit report is there, or once the check is closed.
     */
    @Transactional
    public void refresh(Long appId, CurrentUser user) {
        Application app = scoped(appId, user);
        ClientConfig cfg = config(app);
        if (cfg.obligationsCheck() != null && open(app, cfg)) sync(app, cfg, user);
    }

    private void sync(Application app, ClientConfig cfg, CurrentUser user) {
        ObligationsView v = assess(app, cfg, null);
        BigDecimal now = app.getExistingEmi();
        if (!v.reportFetched() || (now != null && now.compareTo(v.counted()) == 0)) return;
        app.setExistingEmi(v.counted());
        appRepo.save(app);
        record(app, "Existing EMIs ₹" + (now == null ? "0" : now.stripTrailingZeros().toPlainString()) + " → ₹"
                + v.counted().stripTrailingZeros().toPlainString() + " after comparing the sources", user);
        log.info("Application {}: obligations {} -> {}", app.getId(), now, v.counted());
    }

    // ================= gate (called by the workflow and the forms) =================

    /** The check's stage can't be completed while a payment is unexplained. */
    public void checkBeforeLeaving(Application app, String stage) {
        ClientConfig cfg = config(app);
        if (cfg.obligationsCheck() == null || !cfg.obligationsCheck().stage().equals(stage)) return;
        String names = assess(app, cfg, null).items().stream().filter(i -> i.counted() == null)
                .map(i -> i.name() + " ₹" + i.monthly().toPlainString()).collect(Collectors.joining(", "));
        if (!names.isEmpty())
            throw new WorkflowException(QUESTION + ": " + names);
    }

    // ================= helpers =================

    /** Open until the check's stage is left. */
    private static boolean open(Application app, ClientConfig cfg) {
        List<String> order = cfg.stages().stream().map(StageConfig::name).toList();
        return app.getStatus() == AppStatus.ACTIVE
                && order.indexOf(app.getCurrentStage()) <= order.indexOf(cfg.obligationsCheck().stage());
    }

    private static StageConfig stage(ClientConfig cfg) {
        return cfg.stages().stream().filter(s -> s.name().equals(cfg.obligationsCheck().stage())).findFirst().orElseThrow();
    }

    private static BigDecimal sum(List<Item> items, java.util.function.Predicate<Item> which) {
        return items.stream().filter(which).map(Item::monthly).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> response, String key) {
        Object v = response == null ? null : response.get(key);
        return v == null ? List.of() : (List<Map<String, Object>>) v;
    }

    private Application scoped(Long appId, CurrentUser user) {
        return appRepo.findById(appId).filter(a -> a.getClientId().equals(user.clientId()))
                .orElseThrow(() -> new NotFoundException("Application " + appId + " not found"));
    }

    private ClientConfig config(Application app) {
        return props.clients().get(app.getClientId().toLowerCase());
    }

    private void record(Application app, String reason, CurrentUser user) {
        StageHistory h = new StageHistory();
        h.setApplicationId(app.getId());
        h.setToStage(app.getCurrentStage());
        h.setAction(HistoryAction.OBLIGATIONS);
        h.setReason(reason.length() <= 500 ? reason : reason.substring(0, 500));
        h.setActedBy(user.actor());
        h.setActedAt(LocalDateTime.now());
        historyRepo.save(h);
    }
}
