package com.ram.los.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Compares the loans on the credit report with the regular payments in the bank statements.
 * No state and no Spring: the same inputs always give the same lines.
 */
public final class ObligationMatcher {

    private ObligationMatcher() {}

    /** Where a line was seen. */
    public enum Seen { BOTH, REPORT_ONLY, BANK_ONLY }

    /** How the monthly amount is known. */
    public enum Basis { REPORTED, BANK_PAYMENT, ESTIMATED }

    /** 'key' stays the same when the checks are run again, so an officer's decision still applies. */
    public record Line(String key, String name, String type, BigDecimal pending, BigDecimal monthly,
                       Basis basis, int daysOverdue, Seen seen) {}

    /**
     * @param accounts credit report: lender, type, emi (may be missing), outstanding, dpd
     * @param debits   bank statements: party, category, amount
     * @param cardDuePercent share of a card balance counted when the report gives no EMI
     */
    public static List<Line> compare(List<Map<String, Object>> accounts, List<Map<String, Object>> debits,
                                     int cardDuePercent) {
        List<Map<String, Object>> unmatched = new ArrayList<>(debits);
        List<Line> out = new ArrayList<>();

        for (Map<String, Object> a : accounts) {
            String lender = String.valueOf(a.get("lender"));
            String type = String.valueOf(a.get("type"));
            BigDecimal emi = FormEngine.toNumber(a.get("emi"));
            BigDecimal pending = FormEngine.toNumber(a.get("outstanding"));

            Map<String, Object> paid = unmatched.stream().filter(d -> sameLoan(lender, emi, d)).findFirst().orElse(null);
            if (paid != null) unmatched.remove(paid);

            BigDecimal monthly;
            Basis basis;
            if (emi != null) {
                monthly = emi;
                basis = Basis.REPORTED;
            } else if (paid != null) {
                monthly = FormEngine.toNumber(paid.get("amount"));
                basis = Basis.BANK_PAYMENT;
            } else {
                monthly = pending == null ? BigDecimal.ZERO
                        : pending.multiply(BigDecimal.valueOf(cardDuePercent)).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
                basis = Basis.ESTIMATED;
            }
            BigDecimal dpd = FormEngine.toNumber(a.get("dpd"));
            out.add(new Line(key("R", lender, type), lender, type, pending, monthly, basis,
                    dpd == null ? 0 : dpd.intValue(), paid != null ? Seen.BOTH : Seen.REPORT_ONLY));
        }

        for (Map<String, Object> d : unmatched) {
            String party = String.valueOf(d.get("party"));
            String category = String.valueOf(d.get("category"));
            out.add(new Line(key("B", party, category), party, category, null,
                    FormEngine.toNumber(d.get("amount")), Basis.BANK_PAYMENT, 0, Seen.BANK_ONLY));
        }
        return out;
    }

    /** The lender's first word appears in the payee, and the amounts agree within 5% (if the report has one). */
    private static boolean sameLoan(String lender, BigDecimal emi, Map<String, Object> debit) {
        String word = lender.trim().split("\\s+")[0].toUpperCase(Locale.ROOT);
        String party = String.valueOf(debit.get("party")).toUpperCase(Locale.ROOT);
        if (!List.of(party.split("[^A-Z0-9]+")).contains(word)) return false;
        BigDecimal amount = FormEngine.toNumber(debit.get("amount"));
        if (emi == null) return true;
        return amount.subtract(emi).abs().compareTo(emi.multiply(new BigDecimal("0.05"))) <= 0;
    }

    private static String key(String source, String name, String type) {
        String k = source + ":" + (name + ":" + type).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9:]+", "_");
        return k.length() <= 120 ? k : k.substring(0, 120);
    }
}
