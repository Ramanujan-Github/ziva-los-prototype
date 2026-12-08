package com.ram.los.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.ram.los.config.LosProperties.ReasonCategory;

class ReasonClassifierTest {

    private final ReasonClassifier classifier = new ReasonClassifier();

    private final List<ReasonCategory> categories = List.of(
            new ReasonCategory("DOCUMENT_UNCLEAR", "Document unclear", List.of("blurred", "unclear")),
            new ReasonCategory("INCOME_MISMATCH", "Income mismatch", List.of("income", "salary")),
            new ReasonCategory("OTHER", "Other", List.of()));

    @Test
    void picksTheCategoryWithMostKeywordHits() {
        assertEquals("INCOME_MISMATCH", classifier.classify("Salary slip shows lower income", categories));
        assertEquals("DOCUMENT_UNCLEAR", classifier.classify("Bank statement is BLURRED", categories));
    }

    @Test
    void fallsBackToOther_orNullWhenThereIsNoOther() {
        assertEquals("OTHER", classifier.classify("Customer asked to call back", categories));
        assertNull(classifier.classify("anything", List.of(categories.get(0))));
        assertNull(classifier.classify(null, categories));
    }
}
