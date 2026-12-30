package com.ram.los.integration.mock;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;
import com.ram.los.integration.IntegrationContext;
import com.ram.los.integration.IntegrationResult;

/**
 * Credit bureau pull: score and existing loans. The score replaces the declared CIBIL score
 * and the EMIs become the existing obligations, so rules and FOIR use bureau data.
 * Demo PANs: if the 4 digits are 0300-0900 they are the score (e.g. RISKY0600K → 600).
 */
@Component
class MockBureauPull extends MockProvider {

    private static final List<Map<String, Object>> LOANS = List.of(
            Map.of("lender", "HDFC Bank", "type", "PERSONAL_LOAN", "emi", 8500, "outstanding", 210000),
            Map.of("lender", "Bajaj Finance", "type", "CONSUMER_LOAN", "emi", 2300, "outstanding", 18000),
            Map.of("lender", "SBI Card", "type", "CREDIT_CARD", "emi", 4000, "outstanding", 56000));

    /** The loans reported for a PAN. The bank statement mock uses them too, so the two agree. */
    static List<Map<String, Object>> accounts(String pan) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < seed(pan) % 3; i++) out.add(new LinkedHashMap<>(LOANS.get(i)));
        if (pan.endsWith("H")) {                                    // a card reported without an EMI
            Map<String, Object> card = new LinkedHashMap<>(LOANS.get(2));
            card.put("emi", null);
            out.add(card);
        }
        return out;
    }

    @Override
    public IntegrationKind kind() {
        return IntegrationKind.BUREAU_PULL;
    }

    @Override
    public IntegrationResult call(IntegrationContext ctx) {
        String pan = ctx.require("lead", "pan", "PAN in the Lead form");
        simulateLatency();

        int digits = Integer.parseInt(pan.substring(5, 9));
        int score = digits >= 300 && digits <= 900 ? digits : 700 + seed(pan) % 101;

        List<Map<String, Object>> accounts = accounts(pan);
        for (int i = 0; i < accounts.size(); i++) accounts.get(i).put("dpd", score < 650 && i == 0 ? 30 : 0);   // days past due
        int totalEmi = accounts.stream().filter(a -> a.get("emi") != null).mapToInt(a -> (Integer) a.get("emi")).sum();
        String accountsText = accounts.isEmpty() ? "No active loans" : String.join("; ",
                accounts.stream().map(a -> a.get("lender") + " " + a.get("type")
                        + (a.get("emi") == null ? " (no EMI reported)" : " ₹" + a.get("emi") + "/m")
                        + ((Integer) a.get("dpd") > 0 ? " (" + a.get("dpd") + " DPD)" : "")).toList());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("score", score);
        response.put("enquiriesLast6Months", seed(pan) % 5);
        response.put("activeAccounts", accounts.size());
        response.put("totalEmi", totalEmi);
        response.put("accountsSummary", accountsText);
        response.put("accounts", accounts);

        String summary = "Score " + score + ", " + accounts.size() + " active loan(s), EMIs ₹" + totalEmi + "/month";
        return new IntegrationResult(IntegrationStatus.SUCCESS, summary, Map.of("pan", pan), response,
                Map.of("cibilScore", score, "existingEmi", BigDecimal.valueOf(totalEmi)));
    }
}
