package com.ram.los.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.ram.los.config.LosProperties.RiskConfig;
import com.ram.los.dto.RiskView;
import com.ram.los.dto.RiskView.Category;

class RiskAssessorTest {

    private static final RiskConfig CFG = new RiskConfig(90, 24, 30, 12, 700, 2);
    private static final Map<String, Object> BANK = Map.of("emiBounces", 0);
    private static final Map<String, Object> NEW_HERE = Map.of("existingCustomer", false, "loans", List.of());

    /** A loan that was 'days' late, 'monthsAgo' months ago. */
    private static Map<String, Object> loan(int days, int monthsAgo, Map<String, Object> extra) {
        List<Integer> history = new ArrayList<>(java.util.Collections.nCopies(36, 0));
        history.set(monthsAgo, days);
        Map<String, Object> m = new HashMap<>(Map.of("lender", "Bank", "type", "CAR_LOAN", "dpd", 0, "history", history));
        m.putAll(extra);
        return m;
    }

    private static Map<String, Object> report(int score, List<Map<String, Object>> accounts) {
        return Map.of("score", score, "accounts", accounts, "pastAccounts", List.of());
    }

    private static Category rate(Map<String, Object> loan) {
        return RiskAssessor.assess(report(750, List.of(loan)), BANK, NEW_HERE, true, CFG).category();
    }

    @Test
    void lateness_countsByHowMuchAndHowLongAgo() {
        assertEquals(Category.LOW, rate(loan(0, 0, Map.of())));
        assertEquals(Category.LOW, rate(loan(29, 1, Map.of())));
        assertEquals(Category.MEDIUM, rate(loan(30, 11, Map.of())));
        assertEquals(Category.LOW, rate(loan(30, 12, Map.of())));                 // older than 12 months
        assertEquals(Category.HIGH, rate(loan(90, 23, Map.of())));
        assertEquals(Category.LOW, rate(loan(90, 24, Map.of())));                 // older than 24 months
    }

    @Test
    void seriousMarks_areAlwaysHigh_andSettledIsMedium() {
        assertEquals(Category.HIGH, rate(loan(0, 0, Map.of("classification", "SUBSTANDARD"))));
        assertEquals(Category.HIGH, rate(loan(0, 0, Map.of("status", "WRITTEN_OFF"))));
        assertEquals(Category.HIGH, rate(loan(0, 0, Map.of("legalCase", true))));
        assertEquals(Category.HIGH, rate(loan(0, 0, Map.of("wilfulDefault", true))));
        assertEquals(Category.MEDIUM, rate(loan(0, 0, Map.of("status", "SETTLED"))));
    }

    @Test
    void ourOwnRecords_countEvenIfTheCreditReportIsClean() {
        Map<String, Object> own = Map.of("existingCustomer", true, "loans", List.of(loan(0, 0, Map.of("seized", true))));
        RiskView v = RiskAssessor.assess(report(780, List.of()), BANK, own, true, CFG);
        assertEquals(Category.HIGH, v.category());
        assertTrue(v.existingCustomer());
    }

    @Test
    void neverBorrowed_isNotHighRisk_andMissingChecksAreNotLowRisk() {
        assertEquals(Category.NO_HISTORY, RiskAssessor.assess(report(750, List.of()), BANK, NEW_HERE, true, CFG).category());
        RiskView v = RiskAssessor.assess(null, BANK, null, true, CFG);
        assertEquals(Category.INCOMPLETE, v.category());
        assertEquals(2, v.toCheck().size());
    }

    @Test
    void averageScoreOrBounces_areMedium() {
        List<Map<String, Object>> clean = List.of(loan(0, 0, Map.of()));
        assertEquals(Category.MEDIUM, RiskAssessor.assess(report(699, clean), BANK, NEW_HERE, true, CFG).category());
        assertEquals(Category.MEDIUM, RiskAssessor.assess(report(750, clean), Map.of("emiBounces", 2), NEW_HERE, true, CFG).category());
    }
}
