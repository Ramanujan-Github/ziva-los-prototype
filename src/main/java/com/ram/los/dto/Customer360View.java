package com.ram.los.dto;

import java.util.List;

/** Everything known about a customer on one page, with a suggested next step. Credit still decides. */
public record Customer360View(Suggestion suggestion, List<String> toResolve, List<String> toRefer,
                              RiskView risk, List<CoApplicantFinding> coApplicants, boolean outsideLimits, List<FixOption> fixes, List<Section> sections) {

    public enum Suggestion { INCOMPLETE, ASK_CUSTOMER, REFER, PROCEED }

    public record Section(String title, List<Fact> facts) {}

    /** 'format': TEXT, MONEY or PERCENT. 'flagged': needs attention. 'source': where it came from. */
    public record Fact(String label, Object value, String format, boolean flagged, String source) {}
}
