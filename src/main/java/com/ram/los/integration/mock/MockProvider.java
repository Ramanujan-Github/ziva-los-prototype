package com.ram.los.integration.mock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;

import com.ram.los.integration.IntegrationProvider;

/**
 * Base for the mock providers. Results are made up but repeatable: the same PAN or
 * account number always gives the same answer, so a demo behaves the same every time.
 */
abstract class MockProvider implements IntegrationProvider {

    @Value("${los.mock.latency-ms:0}")
    private int latencyMs;

    @Override
    public String provider() {
        return "mock";
    }

    /** Pretend to wait for the network, so the UI shows a realistic delay. */
    protected void simulateLatency() {
        if (latencyMs <= 0) return;
        try {
            Thread.sleep(latencyMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** A stable number from a text, for repeatable fake data. */
    protected static int seed(String text) {
        return Math.abs(text.hashCode() % 1_000_000);
    }

    /** Days late per month, latest first: the given months, then on time. */
    protected static List<Integer> months(int count, Integer... latest) {
        List<Integer> out = new ArrayList<>(List.of(latest));
        while (out.size() < count) out.add(0);
        return out;
    }

    /** 24 months without a payment. */
    protected static List<Integer> neverPaid() {
        return Collections.nCopies(24, 180);
    }

    /** How alike two names are, 0-100, by the words they share ("RAVI KUMAR" vs "Ravi Kumar" = 100). */
    protected static int nameMatch(String a, String b) {
        Set<String> x = words(a), y = words(b);
        if (x.isEmpty() || y.isEmpty()) return 0;
        Set<String> common = new HashSet<>(x);
        common.retainAll(y);
        return (int) Math.round(200.0 * common.size() / (x.size() + y.size()));
    }

    private static Set<String> words(String s) {
        return new HashSet<>(Arrays.asList(s.toUpperCase(Locale.ROOT).trim().split("[^A-Z]+")))
                .stream().filter(w -> !w.isEmpty()).collect(java.util.stream.Collectors.toSet());
    }
}
