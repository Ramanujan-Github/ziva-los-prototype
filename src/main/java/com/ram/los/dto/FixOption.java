package com.ram.los.dto;

import java.math.BigDecimal;

/**
 * One change that would bring the file within the FOIR and LTV limits, with the figures after it.
 * 'lender' and 'pending' are for CLOSE_LOAN, 'extraIncome' for ADD_INCOME.
 */
public record FixOption(Type type, BigDecimal loanAmount, int tenureMonths, BigDecimal emi, BigDecimal foir,
                        BigDecimal ltv, String lender, BigDecimal pending, BigDecimal extraIncome) {

    public enum Type { REDUCE_LOAN, EXTEND_TENURE, REDUCE_AND_EXTEND, CLOSE_LOAN, ADD_INCOME }
}
