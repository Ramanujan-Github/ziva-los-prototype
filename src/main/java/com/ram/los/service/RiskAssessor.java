package com.ram.los.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.ram.los.config.LosProperties.RiskConfig;
import com.ram.los.dto.RiskView;
import com.ram.los.dto.RiskView.Account;
import com.ram.los.dto.RiskView.Category;
import com.ram.los.dto.RiskView.Reason;

/**
 * Sorts a customer into high, medium or low risk from their repayment record: our own loan records,
 * the credit report and bounced payments. Fixed rules, so every result comes with its reasons.
 */
public final class RiskAssessor {

    private RiskAssessor() {}

    /** Any input may be null if it wasn't fetched. 'own' is null too when the client has no such check: say so with 'ownExpected'. */
    public static RiskView assess(Map<String, Object> report, Map<String, Object> bank, Map<String, Object> own,
                                  boolean ownExpected, RiskConfig cfg) {
        List<Account> accounts = new ArrayList<>();
        list(own, "loans").forEach(m -> accounts.add(account(m, true)));
        list(report, "accounts").forEach(m -> accounts.add(account(m, false)));
        list(report, "pastAccounts").forEach(m -> accounts.add(account(m, false)));

        List<Reason> reasons = new ArrayList<>();
        for (Account a : accounts) reasonsFor(a, cfg, reasons);

        BigDecimal bounces = bank == null ? null : FormEngine.toNumber(bank.get("emiBounces"));
        if (bounces != null && bounces.intValue() >= cfg.mediumBounces())
            reasons.add(new Reason(Category.MEDIUM, bounces.intValue() + " EMI payments bounced in six months"));
        BigDecimal score = report == null ? null : FormEngine.toNumber(report.get("score"));
        if (!accounts.isEmpty() && score != null && score.intValue() < cfg.goodScore())
            reasons.add(new Reason(Category.MEDIUM, "Credit score " + score.intValue() + " is below " + cfg.goodScore()));
        reasons.sort((x, y) -> x.level().compareTo(y.level()));

        List<String> toCheck = new ArrayList<>();
        // reports fetched before this check existed have no repayment history
        if (report == null || report.get("pastAccounts") == null) toCheck.add("Run the credit bureau check to get the repayment history");
        if (ownExpected && own == null) toCheck.add("Run the own loan records check to see if this is an existing customer");
        if (bank == null) toCheck.add("Run the bank statements check to see bounced payments");

        // a serious finding stands even if something else is still missing
        boolean high = !reasons.isEmpty() && reasons.get(0).level() == Category.HIGH;
        Category category = high ? Category.HIGH
                : !toCheck.isEmpty() ? Category.INCOMPLETE
                : !reasons.isEmpty() ? Category.MEDIUM
                : accounts.isEmpty() ? Category.NO_HISTORY : Category.LOW;
        return new RiskView(category, own == null ? null : Boolean.TRUE.equals(own.get("existingCustomer")),
                reasons, toCheck, accounts);
    }

    private static void reasonsFor(Account a, RiskConfig cfg, List<Reason> out) {
        String loan = a.lender() + " " + a.type().toLowerCase().replace('_', ' ');
        int before = out.size();
        if (a.npa() && !a.status().equals("WRITTEN_OFF")) high(out, loan + " is an NPA" + (a.daysOverdue() > 0 ? ", " + a.daysOverdue() + " days overdue" : ""));
        if (a.status().equals("WRITTEN_OFF")) high(out, loan + " was written off");
        if (a.wilfulDefault()) high(out, loan + " is reported as a wilful default");
        if (a.legalCase()) high(out, loan + " has a legal case for recovery");
        if (a.seized()) high(out, "The security for " + loan + " was seized");
        if (out.size() > before) return;                    // already high: being late as well adds nothing

        if (a.worst(cfg.highMonths()) >= cfg.highDpd())
            high(out, loan + " was " + a.worst(cfg.highMonths()) + " days late in the last " + cfg.highMonths() + " months");
        else if (a.worst(cfg.mediumMonths()) >= cfg.mediumDpd())
            out.add(new Reason(Category.MEDIUM, loan + " was " + a.worst(cfg.mediumMonths()) + " days late in the last "
                    + cfg.mediumMonths() + " months"));
        if (a.status().equals("SETTLED")) out.add(new Reason(Category.MEDIUM, loan + " was settled for less than was owed"));
    }

    private static void high(List<Reason> out, String text) {
        out.add(new Reason(Category.HIGH, text));
    }

    private static Account account(Map<String, Object> m, boolean own) {
        List<Integer> history = m.get("history") instanceof List<?> h
                ? h.stream().map(x -> ((Number) x).intValue()).toList() : List.of();
        int overdue = m.get("dpd") instanceof Number n ? n.intValue() : 0;
        return new Account(String.valueOf(m.get("lender")), String.valueOf(m.get("type")), own,
                String.valueOf(m.getOrDefault("status", "ACTIVE")), String.valueOf(m.getOrDefault("classification", "STANDARD")),
                overdue, history, Boolean.TRUE.equals(m.get("legalCase")), Boolean.TRUE.equals(m.get("wilfulDefault")),
                Boolean.TRUE.equals(m.get("seized")));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> m, String key) {
        return m != null && m.get(key) instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
    }
}
