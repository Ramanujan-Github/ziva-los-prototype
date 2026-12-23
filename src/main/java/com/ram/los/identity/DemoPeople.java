package com.ram.los.identity;

import java.time.LocalDate;

import com.ram.los.ckyc.CkycRecord;

/** Made-up people for the mock providers. The same key always gives the same person. */
public final class DemoPeople {

    private DemoPeople() {}

    private static final String[][] PEOPLE = {
        // name, gender, father, mother
        {"RAVI KUMAR SUBRAMANIAN", "MALE", "SUBRAMANIAN NATARAJAN", "LAKSHMI SUBRAMANIAN"},
        {"PRIYA LAKSHMI RAGHAVAN", "FEMALE", "RAGHAVAN IYER", "KAMALA RAGHAVAN"},
        {"MOHAMMED IMRAN SHERIFF", "MALE", "ABDUL SHERIFF", "FATHIMA SHERIFF"},
        {"ANITHA MARY JOSEPH", "FEMALE", "JOSEPH THOMAS", "ROSE JOSEPH"},
    };
    private static final String[] ADDRESSES = {
        "12, Gandhi Street, Velachery, Chennai 600042",
        "4/7, Lake View Road, Tambaram, Chennai 600045",
        "28, Market Road, Gandhipuram, Coimbatore 641012",
        "9, Temple Street, Srirangam, Tiruchirappalli 620006",
        "51, North Car Street, Madurai 625001",
    };

    public static int seed(String key) {
        return Math.abs(key.hashCode() % 1_000_000);
    }

    public static String name(String key) {
        return PEOPLE[seed(key) % PEOPLE.length][0];
    }

    /** Everything a CKYC record holds. */
    public static CkycRecord full(String key, String pan) {
        int s = seed(key);
        String[] p = PEOPLE[s % PEOPLE.length];
        return new CkycRecord(p[0], date(1970 + s % 28, s), p[1], p[2], p[3], pan,
                p[0].toLowerCase().replace(' ', '.') + "@example.com",
                ADDRESSES[s % ADDRESSES.length], ADDRESSES[(s + 2) % ADDRESSES.length], date(2018 + s % 8, s));
    }

    /** What Aadhaar holds: name, date of birth, gender and one address. No PAN, parents or email. */
    public static CkycRecord aadhaar(String key) {
        CkycRecord r = full(key, null);
        return new CkycRecord(r.fullName(), r.dateOfBirth(), r.gender(), null, null, null, null,
                r.currentAddress(), null, null);
    }

    private static String date(int year, int s) {
        return LocalDate.of(year, 1 + s % 12, 1 + s % 28).toString();
    }
}
