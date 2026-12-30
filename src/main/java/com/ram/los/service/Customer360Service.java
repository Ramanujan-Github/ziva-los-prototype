package com.ram.los.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.CoApplicantFinding;
import com.ram.los.dto.CreditSummary;
import com.ram.los.dto.Customer360View;
import com.ram.los.dto.Customer360View.Fact;
import com.ram.los.dto.Customer360View.Section;
import com.ram.los.dto.Customer360View.Suggestion;
import com.ram.los.dto.ObligationsView;
import com.ram.los.dto.RiskBadge;
import com.ram.los.dto.RiskView;
import com.ram.los.entity.Application;
import com.ram.los.enums.FormStatus;
import com.ram.los.enums.IntegrationKind;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.FormSubmissionRepository;
import com.ram.los.security.CurrentUser;

import lombok.RequiredArgsConstructor;

/**
 * One page about the customer: identity, income, obligations, property and repayment behaviour.
 * It fetches nothing itself. It reads what was already fetched with consent, and says what is missing.
 */
@Service
@RequiredArgsConstructor
public class Customer360Service {

    /** Declared income may differ from bank credits by this much before it is questioned. */
    private static final BigDecimal INCOME_TOLERANCE = new BigDecimal("0.20");

    private final ApplicationRepository appRepo;
    private final FormSubmissionRepository formRepo;
    private final LosProperties props;
    private final IntegrationService integrations;
    private final ObligationService obligations;
    private final CoApplicantService coApplicants;
    private final KycPrefill kyc;
    private final CreditCalc creditCalc;
    private final RuleEngine rules;
    private final FormEngine engine;

    @Transactional(readOnly = true)
    public Customer360View view(Long appId, CurrentUser user) {
        Application app = appRepo.findById(appId).filter(a -> a.getClientId().equals(user.clientId()))
                .orElseThrow(() -> new NotFoundException("Application " + appId + " not found"));
        ClientConfig cfg = props.clients().get(app.getClientId().toLowerCase());
        if (!cfg.creditVisibleTo(user.role()))
            throw new ForbiddenActionException("The customer view is not visible to " + user.role());

        Map<IntegrationKind, Map<String, Object>> results = integrations.latestResults(appId);
        Map<String, Object> pan = results.get(IntegrationKind.PAN_VERIFY);
        Map<String, Object> report = results.get(IntegrationKind.BUREAU_PULL);
        Map<String, Object> bank = results.get(IntegrationKind.ACCOUNT_AGGREGATOR);
        ObligationsView due = obligations.assess(app);
        CreditSummary credit = creditCalc.summarize(app, cfg);

        List<CoApplicantFinding> people = coApplicants.findings(app);

        List<String> ask = new ArrayList<>();
        List<String> refer = new ArrayList<>();
        List<Section> sections = List.of(
                identity(app, cfg, pan, ask),
                income(app, bank, ask),
                obligations(due, ask),
                property(app, cfg),
                behaviour(app, report, bank, due, refer),
                affordability(app, credit, cfg, people, refer));
        if (cfg.rules() != null)
            rules.fire(app, cfg.rules()).forEach((track, why) ->
                    refer.add(track.replace('_', ' ') + " check needed by the client's rules"));

        RiskView risk = cfg.riskCheck() == null ? null : RiskAssessor.assess(forThisPan(report, app), bank,
                forThisPan(results.get(IntegrationKind.LOAN_RECORDS), app),
                integrations.offers(cfg, IntegrationKind.LOAN_RECORDS), cfg.riskCheck());
        if (risk != null) {
            if (risk.category() == RiskView.Category.HIGH) refer.add("High risk customer, see the reasons below");
            if (risk.category() == RiskView.Category.INCOMPLETE) ask.addAll(risk.toCheck());
        }

        for (CoApplicantFinding p : people) {
            if (!p.checked()) ask.add("Check co-applicant " + p.name());
            else if (p.risk() != null && p.risk().category() == RiskView.Category.HIGH)
                refer.add("Co-applicant " + p.name() + " is high risk, see the reasons below");
            if (!p.unexplained().isEmpty() && !settled(app))
                ask.add("Ask co-applicant " + p.name() + " about payments not on their credit report: " + String.join(", ", p.unexplained()));
        }

        boolean complete = pan != null && report != null && bank != null && (due == null || due.bankFetched());
        Suggestion s = !complete ? Suggestion.INCOMPLETE
                : !ask.isEmpty() ? Suggestion.ASK_CUSTOMER
                : !refer.isEmpty() ? Suggestion.REFER : Suggestion.PROCEED;
        return new Customer360View(s, ask, refer, risk, people, !credit.withinFoir() || !credit.withinLtv(),
                AffordabilityAdvisor.options(app, due, cfg, creditCalc), sections);
    }

    /** A result fetched for another PAN (corrected since) says nothing about this customer. */
    private Map<String, Object> forThisPan(Map<String, Object> result, Application app) {
        if (result == null || result.get("pan") == null) return result;
        Object pan = formRepo.findByApplicationIdAndFormKey(app.getId(), "lead")
                .map(f -> engine.read(f.getData()).get("pan")).orElse(null);
        return pan == null || pan.equals(result.get("pan")) ? result : null;
    }

    /** Only the category, for the badge on the application page. */
    @Transactional(readOnly = true)
    public RiskBadge badge(Long appId, CurrentUser user) {
        Customer360View v = view(appId, user);
        if (v.risk() == null) return new RiskBadge(null, false);
        RiskView.Category own = v.risk().category();
        List<RiskView.Category> others = v.coApplicants().stream()
                .map(p -> p.checked() ? p.risk().category() : RiskView.Category.INCOMPLETE).toList();
        // the worst one, in this order. Nobody counts as low while someone is still unchecked
        for (RiskView.Category c : List.of(RiskView.Category.HIGH, RiskView.Category.INCOMPLETE, RiskView.Category.MEDIUM)) {
            if (own == c) return new RiskBadge(c, false);
            if (others.contains(c)) return new RiskBadge(c, true);
        }
        return new RiskBadge(own, false);
    }

    /** The CAM records what the officer found, so once it is submitted open questions are settled. */
    private boolean settled(Application app) {
        return formRepo.findByApplicationIdAndFormKey(app.getId(), "cam")
                .filter(f -> f.getStatus() == FormStatus.SUBMITTED).isPresent();
    }

    private Section identity(Application app, ClientConfig cfg, Map<String, Object> pan, List<String> ask) {
        Map<String, Object> k = cfg.ckyc() != null || cfg.quickStart() != null ? kyc.forApplication(app.getId()) : Map.of();
        String source = String.valueOf(k.getOrDefault("entryMode", "MANUAL"));
        boolean manual = source.equals("MANUAL");
        boolean settled = settled(app);
        if (manual && !settled) ask.add("Identity details were typed by hand. Check them against the original documents");

        Object panNo = formRepo.findByApplicationIdAndFormKey(app.getId(), "lead")
                .map(f -> engine.read(f.getData()).get("pan")).orElse(k.get("pan"));
        List<Long> others = panNo == null ? List.of()
                : formRepo.findMatches("lead", "pan", panNo.toString(), app.getClientId(), app.getId());
        if (!others.isEmpty() && !settled) ask.add("The same PAN is on " + others.size() + " other file(s). Check why");

        List<Fact> f = new ArrayList<>();
        f.add(text("Name", app.getApplicantName(), false, source));
        f.add(text("Date of birth", k.get("dateOfBirth"), false, source));
        f.add(text("PAN", panNo, false, null));
        f.add(text("PAN check", pan == null ? "Not passed yet" : "Name matches", pan == null, "PAN verification"));
        f.add(text("Current address", k.get("currentAddress"), false,
                k.get("addressOnRecord") != null ? "Given by the customer" : source));
        if (k.get("addressOnRecord") != null) f.add(text("Address on record", k.get("addressOnRecord"), true, source));
        f.add(text("Other files with this PAN", others.isEmpty() ? "None" : others.stream()
                .map(id -> "#" + id + appRepo.findById(id).map(a -> " (" + a.getStatus().name().toLowerCase() + ")").orElse(""))
                .collect(Collectors.joining(", ")), !others.isEmpty(), null));
        return new Section("Identity", f);
    }

    private Section income(Application app, Map<String, Object> bank, List<String> ask) {
        BigDecimal credits = bank == null ? null : FormEngine.toNumber(bank.get("avgMonthlyCredit"));
        boolean differs = credits != null && app.getIncome() != null
                && app.getIncome().subtract(credits).compareTo(app.getIncome().multiply(INCOME_TOLERANCE)) > 0;
        if (differs) ask.add("The bank shows much less income than was entered");
        return new Section("Income", List.of(
                money("Income used", app.getIncome(), differs, null),
                money("Average monthly credits", credits, differs, "Bank statements"),
                text("Salary credits", bank == null ? null : bank.get("salaryCredits"), false, "Bank statements"),
                text("Employment", app.getEmploymentType(), false, null)));
    }

    private Section obligations(ObligationsView v, List<String> ask) {
        if (v == null) return new Section("Obligations", List.of(text("Obligations check", "Not used by this client", false, null)));
        boolean understated = v.reportFetched() && v.declared() != null && v.declared().compareTo(v.counted()) < 0;
        if (v.openQuestions() > 0)
            ask.add(v.openQuestions() + " regular payment(s) in the bank statements are not on the credit report");
        return new Section("Obligations (per month)", List.of(
                money("Declared by the customer", v.declared(), understated, "Customer"),
                money("On the credit report", v.reportFetched() ? v.onReport() : null, false, "Credit report"),
                money("Paid from the bank account", v.inBank(), v.openQuestions() > 0, "Bank statements"),
                money("Counted for FOIR", v.reportFetched() ? v.counted() : null, false, null),
                text("Payments to explain", v.openQuestions(), v.openQuestions() > 0, null)));
    }

    private Section property(Application app, ClientConfig cfg) {
        Map<String, Object> cam = formRepo.findByApplicationIdAndFormKey(app.getId(), "cam")
                .map(f -> engine.read(f.getData())).orElse(Map.of());
        return new Section("Property", List.of(
                money("Value of this property", app.getPropertyValue(), false, null),
                money("Loan asked", app.getLoanAmount(), false, null),
                text("Existing charges (CERSAI)", cam.get("cersaiRemarks") == null ? "Not checked yet" : cam.get("cersaiRemarks"),
                        cam.get("cersaiRemarks") == null, "Credit officer"),
                text("Other property owned", "Ask the customer: no single register lists it", false, null)));
    }

    private Section behaviour(Application app, Map<String, Object> report, Map<String, Object> bank,
                              ObligationsView due, List<String> refer) {
        int overdue = due == null ? 0 : due.items().stream().mapToInt(ObligationsView.Item::daysOverdue).max().orElse(0);
        BigDecimal bounces = bank == null ? null : FormEngine.toNumber(bank.get("emiBounces"));
        boolean bounced = bounces != null && bounces.signum() > 0;
        if (overdue > 0) refer.add("A loan is " + overdue + " days overdue");
        if (bounced) refer.add(bounces.toPlainString() + " EMI payment(s) bounced in six months");
        return new Section("Repayment behaviour", List.of(
                text("Credit score", report == null ? app.getCibilScore() : report.get("score"), false,
                        report == null ? "Declared" : "Credit report"),
                text("Longest overdue now", report == null ? null : overdue == 0 ? "None" : overdue + " days", overdue > 0, "Credit report"),
                text("EMI bounces (6 months)", bounces, bounced, "Bank statements"),
                text("Loan enquiries (6 months)", report == null ? null : report.get("enquiriesLast6Months"), false, "Credit report")));
    }

    private Section affordability(Application app, CreditSummary c, ClientConfig cfg, List<CoApplicantFinding> people,
                                  List<String> refer) {
        if (!c.withinFoir()) refer.add("FOIR is above the limit");
        if (!c.withinLtv()) refer.add("LTV is above the limit");
        List<Fact> f = new ArrayList<>(List.of(
                money("EMI on this loan", c.emi(), false, null),
                new Fact("FOIR", c.foir(), "PERCENT", !c.withinFoir(), "Limit " + BigDecimal.valueOf(cfg.maxFoir() * 100).stripTrailingZeros().toPlainString() + "%"),
                new Fact("LTV", c.ltv(), "PERCENT", !c.withinLtv(), "Limit " + BigDecimal.valueOf(cfg.maxLtv() * 100).stripTrailingZeros().toPlainString() + "%"),
                money("Eligible amount", c.eligibleAmount(), !c.requestEligible(), null)));

        // shown next to the FOIR above, not instead of it: whose income counts is the lender's policy
        List<CoApplicantFinding> checked = people.stream().filter(CoApplicantFinding::checked).toList();
        if (!checked.isEmpty()) {
            BigDecimal income = checked.stream().map(CoApplicantFinding::income).reduce(app.getIncome(), BigDecimal::add);
            BigDecimal emis = checked.stream().map(CoApplicantFinding::emis).reduce(c.emi(), BigDecimal::add)
                    .add(app.getExistingEmi() == null ? BigDecimal.ZERO : app.getExistingEmi());
            BigDecimal foir = emis.divide(income, 4, java.math.RoundingMode.HALF_UP);
            boolean above = foir.compareTo(BigDecimal.valueOf(cfg.maxFoir())) > 0;
            if (above && c.withinFoir()) refer.add("FOIR is above the limit once the co-applicants' loans are counted");
            f.add(2, new Fact("FOIR with co-applicants", foir, "PERCENT", above, "Everyone's income and EMIs"));
        }
        return new Section("Affordability", f);
    }

    private static Fact text(String label, Object value, boolean flagged, String source) {
        return new Fact(label, value, "TEXT", flagged, source);
    }

    private static Fact money(String label, BigDecimal value, boolean flagged, String source) {
        return new Fact(label, value, "MONEY", flagged, source);
    }
}
