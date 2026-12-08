package com.ram.los.service;

import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import com.ram.los.config.LosProperties.ReasonCategory;

/**
 * Sorts a free-text remark into a reason category by its keywords. Used for send-backs
 * recorded before categories existed. A trained text classifier could replace this
 * without changing anything else.
 */
@Component
public class ReasonClassifier {

    /** The category whose keywords appear most often in the text, or OTHER / null if none match. */
    public String classify(String text, List<ReasonCategory> categories) {
        if (text == null || categories == null || categories.isEmpty()) return null;
        String t = text.toLowerCase(Locale.ROOT);
        String best = null;
        int bestHits = 0;
        for (ReasonCategory c : categories) {
            if (c.keywords() == null) continue;
            int hits = 0;
            for (String k : c.keywords()) if (t.contains(k.toLowerCase(Locale.ROOT))) hits++;
            if (hits > bestHits) { best = c.code(); bestHits = hits; }
        }
        if (best != null) return best;
        return categories.stream().anyMatch(c -> "OTHER".equals(c.code())) ? "OTHER" : null;
    }
}
