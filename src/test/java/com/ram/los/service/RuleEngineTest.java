package com.ram.los.service;

import com.ram.los.config.LosProperties.RuleConfig;
import com.ram.los.entity.Application;
import com.ram.los.enums.EmploymentType;
import com.ram.los.enums.RuleOp;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RuleEngineTest {

    private final RuleEngine engine = new RuleEngine();

    private final List<RuleConfig> nivaraRules = List.of(
            new RuleConfig("cibilScore", RuleOp.LT, "650", "CREDIT_VERIF"),
            new RuleConfig("employmentType", RuleOp.EQ, "SELF_EMP", "CREDIT_VERIF"),
            new RuleConfig("loanAmount", RuleOp.GT, "5000000", "CREDIT_VERIF"));

        private Application app(EmploymentType emp, Integer cibil, double loan) {
        Application a = new Application();
        a.setEmploymentType(emp);
        a.setCibilScore(cibil);
        a.setLoanAmount(java.math.BigDecimal.valueOf(loan));
        return a;
    }

    @Test
    void cleanProfile_firesNoRules() {
        assertTrue(engine.fire(app(EmploymentType.SALARIED, 720, 2000000), nivaraRules).isEmpty());
    }

    @Test
    void riskyProfile_firesBothRules_mergedIntoOneTrack() {
        Map<String, String> fired = engine.fire(app(EmploymentType.SELF_EMP, 600, 2000000), nivaraRules);

        assertEquals(1, fired.size());
        assertEquals("cibilScore LT 650; employmentType EQ SELF_EMP", fired.get("CREDIT_VERIF"));
    }

    @Test
    void boundaryValues_areExclusive() {
        // exactly 650 is NOT below 650; exactly 50L is NOT above 50L
        assertTrue(engine.fire(app(EmploymentType.SALARIED, 650, 5000000), nivaraRules).isEmpty());
    }

    @Test
    void missingField_doesNotFire() {
        Application a = app(EmploymentType.SALARIED, 720, 2000000);
        a.setCibilScore(null);
        assertTrue(engine.fire(a, nivaraRules).isEmpty());
    }

    @Test
    void noRules_firesNothing() {
        assertTrue(engine.fire(app(EmploymentType.SELF_EMP, 500, 1), null).isEmpty());
    }
}