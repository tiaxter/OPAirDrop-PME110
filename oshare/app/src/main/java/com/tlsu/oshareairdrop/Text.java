package com.tlsu.oshareairdrop;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * User-facing text in the system language. The bridge runs inside OShare and Mosey,
 * whose resources are not ours, so the tables are compiled in (see Translations).
 */
final class Text {
    static volatile Supplier<List<Locale>> locales = () -> List.of(Locale.getDefault());
    private static final Map<String, Map<String, String>> TABLES = new HashMap<>();
    private Text() {}

    static String get(String key) {
        String value = table(tag(locales.get())).get(key);
        if (value == null) value = table("en").get(key);
        return value == null ? key : value;
    }

    /** Every parameterised text has a single {0} placeholder. */
    static String get(String key, Object argument) { return get(key).replace("{0}", String.valueOf(argument)); }

    /** First preferred language with a translation; English otherwise. */
    static String tag(List<Locale> preferred) {
        for (Locale locale : preferred) {
            String tag = tag(locale);
            if (tag != null) return tag;
        }
        return "en";
    }

    private static String tag(Locale locale) {
        String language = locale.getLanguage(), region = locale.getCountry();
        switch (language) {
            case "zh": return locale.getScript().equals("Hant") || (locale.getScript().isEmpty()
                    && (region.equals("TW") || region.equals("HK") || region.equals("MO"))) ? "zh-TW" : "zh-CN";
            case "pt": return region.equals("BR") ? "pt-BR" : "pt";
            case "in": return "id";
            case "tl": return "fil";
            // ColorOS languages without a translation of their own.
            case "ug": case "bo": return "zh-CN";
            case "kea": return "pt";
            default: return Translations.source(language) == null ? null : language;
        }
    }

    static synchronized Map<String, String> table(String tag) {
        return TABLES.computeIfAbsent(tag, name -> {
            Map<String, String> values = new HashMap<>();
            for (String line : Translations.source(name).split("\n")) {
                int separator = line.indexOf('=');
                if (separator > 0) values.put(line.substring(0, separator), line.substring(separator + 1));
            }
            return values;
        });
    }
}
