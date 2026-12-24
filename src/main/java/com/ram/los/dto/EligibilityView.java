package com.ram.los.dto;

import java.util.List;

/**
 * An early indication for sales, not a credit decision. It gives reasons in words only,
 * because FOIR and LTV figures are visible to credit and ops alone.
 */
public record EligibilityView(Result result, List<String> reasons) {
    public enum Result { LIKELY, NEEDS_REVIEW, NOT_ELIGIBLE }
}
