package com.ram.los.service;

import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.CreditSummary;
import com.ram.los.entity.Application;
import com.ram.los.exception.WorkflowException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CreditCalcTest {

    private final CreditCalc calc = new CreditCalc();

    // Nivara-like config: 11.5% ROI, FOIR 50%, LTV 80%
    private final ClientConfig cfg = new ClientConfig(
            "HOME_LOAN", 11.5, "DOC_VERIFICATION", "DISBURSED",
            0.5, 0.8, List.of("CAM"), List.of(), List.of());

    private Application app(double loan) {
        Application a = new Application();
        a.setIncome(50000.0);
        a.setExistingEmi(5000.0);
        a.setPropertyValue(3000000.0);
        a.setLoanAmount(loan);
        a.setTenureMonths(240);
        return a;
    }

    @Test
    void ravi_requestAboveFoirLimit_isCappedByFoir() {
        CreditSummary s = calc.summarize(app(2000000), cfg);

        assertEquals(21329, s.emi(), 1);              // standard EMI formula
        assertEquals(0.53, s.foir(), 0.001);
        assertFalse(s.withinFoir());
        assertTrue(s.withinLtv());                     // 20L / 30L = 67% < 80%
        assertEquals(1875417, s.eligibleAmount(), 1);  // FOIR is the binding limit
        assertFalse(s.requestEligible());
    }

    @Test
    void smallerLoan_withinAllLimits_isEligible() {
        CreditSummary s = calc.summarize(app(1500000), cfg);

        assertEquals(0.42, s.foir(), 0.001);
        assertTrue(s.withinFoir());
        assertTrue(s.requestEligible());
    }

    @Test
    void highExistingEmis_giveZeroEligibility() {
        Application a = app(1000000);
        a.setExistingEmi(30000.0);                     // already above 50% of income

        CreditSummary s = calc.summarize(a, cfg);

        assertEquals(0, s.maxByFoir());
        assertEquals(0, s.eligibleAmount());
        assertFalse(s.requestEligible());
    }

    @Test
    void missingInputs_areRejected() {
        Application a = app(1000000);
        a.setIncome(null);
        assertThrows(WorkflowException.class, () -> calc.summarize(a, cfg));
    }
}