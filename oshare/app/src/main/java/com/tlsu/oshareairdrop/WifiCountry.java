package com.tlsu.oshareairdrop;

import java.util.Locale;

/** Country sent to the radio daemon: where the phone is, not where it was sold. */
final class WifiCountry {
    /** Value used by every earlier release, when nothing better is known. */
    static final String FALLBACK = "CN";
    private WifiCountry() {}

    /** First valid ISO 3166 code: mobile network, then SIM, then the Wi-Fi driver. */
    static String select(String... candidates) {
        String known = known(candidates);
        return known.isEmpty() ? FALLBACK : known;
    }

    /** First valid code, or empty: a guessed country would select a deaf 5 GHz channel. */
    static String known(String... candidates) {
        for (String candidate : candidates) {
            String code = candidate == null ? "" : candidate.trim().toUpperCase(Locale.ROOT);
            if (code.matches("[A-Z]{2}") && !code.equals("XX") && !code.equals("ZZ")) return code;
        }
        return "";
    }
}
