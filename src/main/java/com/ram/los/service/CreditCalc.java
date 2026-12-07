package com.ram.los.service;

import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.CreditSummary;
import com.ram.los.entity.Application;
import com.ram.los.exception.WorkflowException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;

@Service
public class CreditCalc {

    /** 16 significant digits for intermediate maths; final amounts rounded to paise. */
    public static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal TWELVE_HUNDRED = new BigDecimal("1200");

    public CreditSummary summarize(Application a, ClientConfig cfg) {
        if (a.getIncome() == null || a.getLoanAmount() == null
                || a.getPropertyValue() == null || a.getTenureMonths() == null)
            throw new WorkflowException("income, loanAmount, propertyValue and tenureMonths are required");

        BigDecimal r = monthlyRate(cfg.roi());
        int n = a.getTenureMonths();
        BigDecimal existing = a.getExistingEmi() == null ? ZERO : a.getExistingEmi();
        BigDecimal maxFoir = BigDecimal.valueOf(cfg.maxFoir());
        BigDecimal maxLtv = BigDecimal.valueOf(cfg.maxLtv());

        BigDecimal emi = emi(a.getLoanAmount(), r, n);
        BigDecimal foir = existing.add(emi).divide(a.getIncome(), 4, RoundingMode.HALF_UP);
        BigDecimal ltv = a.getLoanAmount().divide(a.getPropertyValue(), 4, RoundingMode.HALF_UP);

        BigDecimal maxEmi = maxFoir.multiply(a.getIncome()).subtract(existing);
        BigDecimal maxByFoir = maxEmi.signum() <= 0 ? money(ZERO) : principal(maxEmi, r, n);
        BigDecimal maxByLtv = money(maxLtv.multiply(a.getPropertyValue()));
        BigDecimal eligible = maxByFoir.min(maxByLtv);

        return new CreditSummary(emi, foir, ltv, maxByFoir, maxByLtv, eligible,
                foir.compareTo(maxFoir) <= 0,
                ltv.compareTo(maxLtv) <= 0,
                a.getLoanAmount().compareTo(eligible) <= 0);
    }

    /** Annual % (e.g. 11.5) to monthly decimal rate. */
    public BigDecimal monthlyRate(double annualRoiPercent) {
        return BigDecimal.valueOf(annualRoiPercent).divide(TWELVE_HUNDRED, MC);
    }

    /** EMI = P·r·(1+r)^n / ((1+r)^n − 1), rounded to paise. */
    public BigDecimal emi(BigDecimal principal, BigDecimal r, int n) {
        if (r.signum() == 0) return principal.divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP);
        BigDecimal f = ONE.add(r).pow(n, MC);
        return principal.multiply(r, MC).multiply(f, MC)
                .divide(f.subtract(ONE), 2, RoundingMode.HALF_UP);
    }

    /** Reverse of EMI: the principal a given EMI can service. */
    public BigDecimal principal(BigDecimal emi, BigDecimal r, int n) {
        BigDecimal f = ONE.add(r).pow(n, MC);
        return emi.multiply(f.subtract(ONE), MC)
                .divide(r.multiply(f, MC), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal money(BigDecimal x) {
        return x.setScale(2, RoundingMode.HALF_UP);
    }
}