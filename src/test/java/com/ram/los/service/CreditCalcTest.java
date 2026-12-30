package com.ram.los.service;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.CreditSummary;
import com.ram.los.entity.Application;
import com.ram.los.exception.WorkflowException;

class CreditCalcTest {

    private final CreditCalc calc = new CreditCalc();

    private final ClientConfig cfg = new ClientConfig(
            "HOME_LOAN", 11.5, "DOC_VERIFICATION", "DISBURSED",
            0.5, 0.8, List.of("CAM"), List.of(), List.of(), null, null, null, null, null, null, null, null, null, null, null, null, null);

    private Application app(String loan) {
        Application a = new Application();
        a.setIncome(new BigDecimal("50000"));
        a.setExistingEmi(new BigDecimal("5000"));
        a.setPropertyValue(new BigDecimal("3000000"));
        a.setLoanAmount(new BigDecimal(loan));
        a.setTenureMonths(240);
        return a;
    }

    @Test
    void ravi_requestAboveFoirLimit_isCappedByFoir() {
        CreditSummary s = calc.summarize(app("2000000"), cfg);

        assertEquals(new BigDecimal("21328.59"), s.emi());          // exact to the paisa
        assertEquals(new BigDecimal("0.5266"), s.foir());
        assertEquals(new BigDecimal("0.6667"), s.ltv());
        assertFalse(s.withinFoir());
        assertTrue(s.withinLtv());
        assertEquals(1875416.76, s.eligibleAmount().doubleValue(), 1.0);
        assertFalse(s.requestEligible());
    }

    @Test
    void smallerLoan_withinAllLimits_isEligible() {
        CreditSummary s = calc.summarize(app("1500000"), cfg);

        assertEquals(new BigDecimal("15996.44"), s.emi());
        assertEquals(new BigDecimal("0.4199"), s.foir());
        assertTrue(s.withinFoir());
        assertTrue(s.requestEligible());
    }

    @Test
    void highExistingEmis_giveZeroEligibility() {
        Application a = app("1000000");
        a.setExistingEmi(new BigDecimal("30000"));

        CreditSummary s = calc.summarize(a, cfg);

        assertEquals(0, s.maxByFoir().signum());
        assertEquals(0, s.eligibleAmount().signum());
        assertFalse(s.requestEligible());
    }

    @Test
    void zeroInterest_splitsPrincipalEvenly() {
        assertEquals(new BigDecimal("10000.00"),
                calc.emi(new BigDecimal("120000"), BigDecimal.ZERO, 12));
    }

    @Test
    void missingInputs_areRejected() {
        Application a = app("1000000");
        a.setIncome(null);
        assertThrows(WorkflowException.class, () -> calc.summarize(a, cfg));
    }
}