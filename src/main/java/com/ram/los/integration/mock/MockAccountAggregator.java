package com.ram.los.integration.mock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.ram.los.enums.EmploymentType;
import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;
import com.ram.los.integration.IntegrationContext;
import com.ram.los.integration.IntegrationResult;

/**
 * Account Aggregator: 6 months of bank statements, analysed. Gives credit an independent view
 * of income (credits into the account) next to the declared income, plus EMI bounces.
 */
@Component
class MockAccountAggregator extends MockProvider {

    /** Payments that leave every month. Demo: a PAN ending in H also pays someone the report doesn't show. */
    private static List<Map<String, Object>> regularDebits(String pan) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> loan : MockBureauPull.accounts(pan))
            if (loan.get("emi") != null && loan.get("dpd") == null)       // an unpaid loan leaves no payments
                out.add(Map.of("party", loan.get("lender").toString().toUpperCase(), "category", "LOAN_EMI", "amount", loan.get("emi")));
        if (pan.endsWith("H")) {
            out.add(Map.of("party", "QUICKRUPEE FINANCE", "category", "LOAN_EMI", "amount", 6200));
            out.add(Map.of("party", "K RAMESH", "category", "TRANSFER", "amount", 5000));
        }
        return out;
    }

    @Override
    public IntegrationKind kind() {
        return IntegrationKind.ACCOUNT_AGGREGATOR;
    }

    @Override
    public IntegrationResult call(IntegrationContext ctx) {
        String pan = ctx.require("lead", "pan", "PAN in the Lead form");
        BigDecimal income = ctx.app().getIncome();
        simulateLatency();

        int seed = seed(pan);
        boolean declared = income != null;                       // not known yet in a quick start
        if (!declared) income = BigDecimal.valueOf(35_000 + seed % 40 * 1_000L);
        // credits seen in the account: 85% to 105% of the declared income
        BigDecimal factor = BigDecimal.valueOf(85 + seed % 21).divide(BigDecimal.valueOf(100));
        BigDecimal avgCredit = income.multiply(factor).setScale(-2, RoundingMode.HALF_UP).setScale(2);
        boolean salaried = ctx.app().getEmploymentType() == EmploymentType.SALARIED;
        boolean lowScore = ctx.app().getCibilScore() != null && ctx.app().getCibilScore() < 650;
        int bounces = lowScore ? 2 : 0;

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("monthsAnalysed", 6);
        response.put("avgMonthlyCredit", avgCredit);
        response.put("avgBalance", income.multiply(BigDecimal.valueOf(0.6)).setScale(0, RoundingMode.HALF_UP));
        response.put("salaryCredits", salaried || !declared ? "DETECTED" : "NOT_APPLICABLE");
        response.put("emiBounces", bounces);
        response.put("regularDebits", regularDebits(pan));

        String summary = "6 months analysed: average credits ₹" + avgCredit.toPlainString()
                + "/month" + (declared ? " vs declared ₹" + income.toPlainString() : "") + ", " + bounces + " EMI bounce(s)";
        return new IntegrationResult(IntegrationStatus.SUCCESS, summary, Map.of("consentFor", "6 months"),
                response, Map.of());
    }
}
