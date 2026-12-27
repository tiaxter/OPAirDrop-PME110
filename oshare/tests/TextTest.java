package com.tlsu.oshareairdrop;

import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class TextTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static String tag(String... languages) {
        return Text.tag(java.util.Arrays.stream(languages).map(Locale::forLanguageTag).toList());
    }

    public static void main(String[] args) {
        Map<String, String> english = Text.table("en");
        for (String tag : Translations.TAGS) {
            Map<String, String> table = Text.table(tag);
            check(table.keySet().equals(english.keySet()), "keys of " + tag);
            table.forEach((key, value) -> check(!value.isBlank()
                    && value.contains("{0}") == english.get(key).contains("{0}"), tag + "." + key));
        }
        check(tag("it-IT", "ja-JP").equals("it"), "first language");
        check(tag("sw-KE", "ja-JP").equals("ja"), "next preferred language");
        check(tag("sw-KE").equals("en") && tag().equals("en"), "English fallback");
        check(tag("zh-Hans-CN").equals("zh-CN") && tag("zh-TW").equals("zh-TW")
                && tag("zh-HK").equals("zh-TW") && tag("zh-Hant-HK").equals("zh-TW")
                && tag("zh-Hans-HK").equals("zh-CN"), "Chinese scripts");
        check(tag("pt-BR").equals("pt-BR") && tag("pt-PT").equals("pt") && tag("es-MX").equals("es"), "regions");
        check(tag("fil-PH").equals("fil") && tag("tl").equals("fil") && tag("id-ID").equals("id")
                && tag("in-ID").equals("id"), "legacy codes");
        check(tag("ug-CN").equals("zh-CN") && tag("bo-CN").equals("zh-CN") && tag("kea-CV").equals("pt")
                && tag("kk-CN").equals("kk"), "ColorOS languages without their own table");
        Text.locales = () -> List.of(Locale.ITALY);
        check(Text.get("cancel").equals("Annulla") && Text.get("sending", "5%").equals("Invio in corso 5%"), "lookup");
        Text.locales = () -> List.of(Locale.GERMANY);
        check(Text.get("cancel").equals("Abbrechen"), "language changes at run time");

        check(WifiCountry.select("it", "cn", "US").equals("IT"), "network country first");
        check(WifiCountry.select("", " it ", "US").equals("IT"), "SIM country second");
        check(WifiCountry.select(null, "", "us").equals("US"), "driver country third");
        check(WifiCountry.select("00", "XX", "ita", null).equals("CN"), "invalid codes");
        check(WifiCountry.known("", "it").equals("IT") && WifiCountry.known(null, "00").isEmpty(), "unknown country");
        System.out.println("Text: " + Translations.TAGS.length + " languages and Wi-Fi country passed");
    }
}
