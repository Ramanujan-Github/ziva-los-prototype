package com.ram.los.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.FixOption;
import com.ram.los.dto.FixOption.Type;
import com.ram.los.dto.ObligationsView;
import com.ram.los.entity.Application;
import com.ram.los.service.ObligationMatcher.Basis;
import com.ram.los.service.ObligationMatcher.Seen;

class AffordabilityAdvisorTest {

    private final CreditCalc calc = new CreditCalc();

    private final ClientConfig cfg = new ClientConfig(
            "HOME_LOAN", 11.5, "DOC_VERIFICATION", "DISBURSED",
            0.5, 0.8, List.of("CAM"), List.of(), List.of(), null, null, null, null, null, null, null, null, null, null, null, null, null);

    private static Application app(int income, int emis, int property, int loan, int months) {
        Application a = new Application();
        a.setIncome(BigDecimal.valueOf(income));
        a.setExistingEmi(BigDecimal.valueOf(emis));
        a.setPropertyValue(BigDecimal.valueOf(property));
        a.setLoanAmount(BigDecimal.valueOf(loan));
        a.setTenureMonths(months);
        return a;
    }

    private static ObligationsView.Item loan(String name, int pending, int emi) {
        return new ObligationsView.Item(name, name, "PERSONAL_LOAN", BigDecimal.valueOf(pending), BigDecimal.valueOf(emi),
                Basis.REPORTED, 0, Seen.BOTH, true, null, null, null);
    }

    private static ObligationsView due(ObligationsView.Item... items) {
        return new ObligationsView(true, true, null, null, null, null, 0, false, List.of(items));
    }

    private static FixOption find(List<FixOption> all, Type type) {
        return all.stream().filter(o -> o.type() == type).findFirst().orElseThrow();
    }

    @Test
    void withinLimits_needsNoAdvice() {
        assertEquals(List.of(), AffordabilityAdvisor.options(app(100000, 0, 3000000, 1000000, 240), null, cfg, calc));
    }

    @Test
    void foirTooHigh_offersEveryWay_andEachOnePasses() {
        // Ravi: FOIR 52.66%, eligible 18,75,416
        List<FixOption> all = AffordabilityAdvisor.options(app(50000, 5000, 3000000, 2000000, 240),
                due(loan("Big", 210000, 3000), loan("Small", 18000, 2000)), cfg, calc);

        assertTrue(all.stream().allMatch(o -> o.foir().doubleValue() <= 0.5 && o.ltv().doubleValue() <= 0.8));
        assertEquals(1870000, find(all, Type.REDUCE_LOAN).loanAmount().intValue());
        assertEquals(336, find(all, Type.EXTEND_TENURE).tenureMonths());            // needs 333.2 months
        assertEquals("Small", find(all, Type.CLOSE_LOAN).lender());                 // the least left to pay
        assertEquals(3000, find(all, Type.ADD_INCOME).extraIncome().intValue());
    }

    @Test
    void ltvTooHigh_onlyASmallerLoanHelps() {
        List<FixOption> all = AffordabilityAdvisor.options(app(200000, 0, 2000000, 1900000, 240), null, cfg, calc);
        assertEquals(List.of(Type.REDUCE_LOAN), all.stream().map(FixOption::type).toList());
        assertEquals(1600000, all.get(0).loanAmount().intValue());
    }

    @Test
    void existingEmisAlreadyAboveTheLimit_noFalseHope() {
        List<FixOption> all = AffordabilityAdvisor.options(app(40000, 30000, 3000000, 1000000, 240), null, cfg, calc);
        assertTrue(all.stream().noneMatch(o -> o.type() == Type.REDUCE_LOAN || o.type() == Type.EXTEND_TENURE));
    }
}
