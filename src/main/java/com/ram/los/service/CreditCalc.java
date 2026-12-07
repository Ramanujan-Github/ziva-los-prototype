package com.ram.los.service;

import org.springframework.stereotype.Service;

import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.CreditSummary;
import com.ram.los.entity.Application;

@Service
public class CreditCalc {

    public CreditSummary summarize(Application a, ClientConfig cfg) {
        if (a.getIncome() == null || a.getLoanAmount() == null
                || a.getPropertyValue() == null || a.getTenureMonths() == null)
                        throw new com.ram.los.exception.WorkflowException(
                    "income, loanAmount, propertyValue and tenureMonths are required");

        double r = cfg.roi() / 12 / 100;          // monthly rate
        int n = a.getTenureMonths();
        double existing = a.getExistingEmi() == null ? 0 : a.getExistingEmi();

        double emi = emi(a.getLoanAmount(), r, n);
        double foir = (existing + emi) / a.getIncome();
        double ltv = a.getLoanAmount() / a.getPropertyValue();

        double maxEmi = cfg.maxFoir() * a.getIncome() - existing;
        double maxByFoir = maxEmi <= 0 ? 0 : principal(maxEmi, r, n);
        double maxByLtv = cfg.maxLtv() * a.getPropertyValue();
        double eligible = Math.min(maxByFoir, maxByLtv);

        return new CreditSummary(
                Math.round(emi), round2(foir), round2(ltv),
                Math.round(maxByFoir), Math.round(maxByLtv), Math.round(eligible),
                foir <= cfg.maxFoir(), ltv <= cfg.maxLtv(), a.getLoanAmount() <= eligible);
    }

    /** EMI = P·r·(1+r)^n / ((1+r)^n − 1) */
    private double emi(double p, double r, int n) {
        double f = Math.pow(1 + r, n);
        return p * r * f / (f - 1);
    }

    /** Reverse of EMI: how much loan a given EMI can support */
    private double principal(double emi, double r, int n) {
        double f = Math.pow(1 + r, n);
        return emi * (f - 1) / (r * f);
    }

    private double round2(double x) {
        return Math.round(x * 100) / 100.0;
    }
}