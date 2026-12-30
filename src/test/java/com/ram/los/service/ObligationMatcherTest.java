package com.ram.los.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.ram.los.service.ObligationMatcher.Basis;
import com.ram.los.service.ObligationMatcher.Line;
import com.ram.los.service.ObligationMatcher.Seen;

class ObligationMatcherTest {

    private static Map<String, Object> loan(String lender, Integer emi, int outstanding) {
        Map<String, Object> m = new HashMap<>(Map.of("lender", lender, "type", "PERSONAL_LOAN", "outstanding", outstanding, "dpd", 0));
        m.put("emi", emi);
        return m;
    }

    private static Map<String, Object> debit(String party, int amount) {
        return Map.of("party", party, "category", "LOAN_EMI", "amount", amount);
    }

    @Test
    void sameLenderAndAmount_isOneLoan_notTwo() {
        List<Line> lines = ObligationMatcher.compare(List.of(loan("HDFC Bank", 8500, 210000)), List.of(debit("ACH HDFC BANK LTD", 8499)), 5);
        assertEquals(1, lines.size());
        assertEquals(Seen.BOTH, lines.get(0).seen());
        assertEquals(new BigDecimal("8500"), lines.get(0).monthly());
    }

    @Test
    void sameLenderButAnotherAmount_isASecondLoan() {
        List<Line> lines = ObligationMatcher.compare(List.of(loan("HDFC Bank", 8500, 210000)), List.of(debit("HDFC BANK", 4000)), 5);
        assertEquals(List.of(Seen.REPORT_ONLY, Seen.BANK_ONLY), lines.stream().map(Line::seen).toList());
    }

    @Test
    void aMissingEmi_comesFromTheBankPayment_elseFromTheBalance() {
        List<Map<String, Object>> card = List.of(loan("SBI Card", null, 56000));
        Line paid = ObligationMatcher.compare(card, List.of(debit("SBI CARD", 3200)), 5).get(0);
        assertEquals(Basis.BANK_PAYMENT, paid.basis());
        assertEquals(new BigDecimal("3200"), paid.monthly());

        Line notSeen = ObligationMatcher.compare(card, List.of(), 5).get(0);
        assertEquals(Basis.ESTIMATED, notSeen.basis());
        assertEquals(new BigDecimal("2800"), notSeen.monthly());
    }
}
