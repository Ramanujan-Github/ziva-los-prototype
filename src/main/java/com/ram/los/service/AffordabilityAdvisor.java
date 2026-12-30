package com.ram.los.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.CreditSummary;
import com.ram.los.dto.FixOption;
import com.ram.los.dto.FixOption.Type;
import com.ram.los.dto.ObligationsView;
import com.ram.los.entity.Application;

/**
 * Works out what would bring a file within the FOIR and LTV limits. Every option is put through the
 * same calculation as the credit assessment, and is only offered if it really passes.
 */
public final class AffordabilityAdvisor {

    /** The longest tenure the application accepts. */
    static final int MAX_TENURE = 360;
    private static final BigDecimal LOAN_STEP = new BigDecimal("10000");
    private static final BigDecimal INCOME_STEP = new BigDecimal("1000");

    private AffordabilityAdvisor() {}

    /** Empty if the file is already within limits. 'due' may be null. */
    public static List<FixOption> options(Application app, ObligationsView due, ClientConfig cfg, CreditCalc calc) {
        CreditSummary now = calc.summarize(app, cfg);
        List<FixOption> out = new ArrayList<>();
        if (now.withinFoir() && now.withinLtv()) return out;

        add(out, Type.REDUCE_LOAN, reduced(app, now), cfg, calc, null, null, null);

        if (now.withinLtv()) {                              // only the monthly payments are the problem
            int before = out.size();
            for (int n = (app.getTenureMonths() / 12 + 1) * 12; n <= MAX_TENURE && out.size() == before; n += 12) {
                Application longer = copy(app);
                longer.setTenureMonths(n);
                add(out, Type.EXTEND_TENURE, longer, cfg, calc, null, null, null);
            }
            if (out.size() == before) reduceAndExtend(out, app, cfg, calc);
            closeALoan(out, app, due, cfg, calc);
            addIncome(out, app, now, cfg, calc);
        } else if (!now.withinFoir()) {
            reduceAndExtend(out, app, cfg, calc);
        }
        return out;
    }

    private static void reduceAndExtend(List<FixOption> out, Application app, ClientConfig cfg, CreditCalc calc) {
        if (app.getTenureMonths() >= MAX_TENURE) return;
        Application longest = copy(app);
        longest.setTenureMonths(MAX_TENURE);
        add(out, Type.REDUCE_AND_EXTEND, reduced(longest, calc.summarize(longest, cfg)), cfg, calc, null, null, null);
    }

    /** The loan with the least left to pay whose EMI makes enough room. */
    private static void closeALoan(List<FixOption> out, Application app, ObligationsView due, ClientConfig cfg, CreditCalc calc) {
        if (due == null || app.getExistingEmi() == null) return;
        due.items().stream()
                .filter(i -> Boolean.TRUE.equals(i.counted()) && i.pending() != null)
                .sorted(Comparator.comparing(ObligationsView.Item::pending))
                .filter(i -> {
                    Application without = copy(app);
                    without.setExistingEmi(app.getExistingEmi().subtract(i.monthly()).max(BigDecimal.ZERO));
                    return add(out, Type.CLOSE_LOAN, without, cfg, calc, i.name(), i.pending(), null);
                }).findFirst();
    }

    /** Income a co-applicant would have to bring. Not offered if it is more than the applicant earns. */
    private static void addIncome(List<FixOption> out, Application app, CreditSummary now, ClientConfig cfg, CreditCalc calc) {
        BigDecimal existing = app.getExistingEmi() == null ? BigDecimal.ZERO : app.getExistingEmi();
        BigDecimal extra = existing.add(now.emi()).divide(BigDecimal.valueOf(cfg.maxFoir()), 2, RoundingMode.CEILING)
                .subtract(app.getIncome()).divide(INCOME_STEP, 0, RoundingMode.CEILING).multiply(INCOME_STEP);
        if (extra.compareTo(app.getIncome()) > 0) return;
        Application with = copy(app);
        with.setIncome(app.getIncome().add(extra));
        add(out, Type.ADD_INCOME, with, cfg, calc, null, null, extra);
    }

    private static Application reduced(Application app, CreditSummary s) {
        Application a = copy(app);
        a.setLoanAmount(s.eligibleAmount().min(app.getLoanAmount())
                .divide(LOAN_STEP, 0, RoundingMode.FLOOR).multiply(LOAN_STEP));
        return a;
    }

    private static boolean add(List<FixOption> out, Type type, Application a, ClientConfig cfg, CreditCalc calc,
                               String lender, BigDecimal pending, BigDecimal extraIncome) {
        if (a.getLoanAmount().signum() <= 0) return false;
        CreditSummary s = calc.summarize(a, cfg);
        if (!s.withinFoir() || !s.withinLtv()) return false;
        return out.add(new FixOption(type, a.getLoanAmount(), a.getTenureMonths(), s.emi(), s.foir(), s.ltv(),
                lender, pending, extraIncome));
    }

    private static Application copy(Application app) {
        Application a = new Application();
        a.setIncome(app.getIncome());
        a.setExistingEmi(app.getExistingEmi());
        a.setPropertyValue(app.getPropertyValue());
        a.setLoanAmount(app.getLoanAmount());
        a.setTenureMonths(app.getTenureMonths());
        return a;
    }
}
