package org.fxt.freexmltoolkit.plugins.findatex;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.google.gson.Gson;

/**
 * The field definitions of the FinDatEx templates EMT, EET, EPT and TPT (two versions each), extracted from
 * their official specifications by {@code scripts/findatex-fields.py} into
 * {@code plugins/findatex/templates.json}. Several versions of one template share their version field;
 * {@link #forVersion} picks the one a file names. Every field carries its flag per {@link Profile} (the
 * regulation or recipient a file is made for).
 */
public final class FinDatExTemplates {

    /** A field: its code ({@code 00010_…}), what it holds and how it is coded. */
    public static final class Field {
        public String code;
        /** The field's number: {@code 12}, {@code 8b} (TPT), {@code 27} (the NUM column of EMT/EET/EPT) */
        public String num;
        public String definition;
        public String codification;
        /** M(andatory), O(ptional), C(onditional), I(ndicative), N(o longer maintained) */
        public String flag;
        /** The flag per profile code ({@code SOLVENCY_II} → {@code M}); profiles without an entry are left out */
        public Map<String, String> flags;
        /** TPT: the FundsXML path of the field, also accepted as a column name */
        public String path;
        /** 0 for the first section of the template */
        public int section;
        /**
         * version, datetime, date, dateList, identifier, identifierType, currency, country, cic, nace, lei,
         * integer, number, text, enum
         */
        public String type;
        public List<String> values;
        public Integer min;
        public Integer max;
        /** TPT: the CIC categories (0-9, A-F) the field applies to; {@code null} for the other templates */
        public String cic;
        /** TPT: per CIC category the sub-categories (fourth character) the field is limited to, or {@code null} */
        public Map<String, String> cicSub;
        /** For an identifier: the field that says how it is coded */
        public String typeField;
        /** For an identifier: what identification type 1 means ({@code isin} or {@code lei}) */
        public String type1;

        /** @return the field's flag for a profile (M, C, O, I, N), or {@code ""} when the profile does not name it */
        public String flagFor(String profile) {
            String value = flags == null ? null : flags.get(profile);
            return value == null ? "" : value;
        }

        /** @return whether the field applies to every instrument (no CIC column, or all 16 categories) */
        public boolean appliesAlways() {
            return cic == null || cic.isEmpty() || cic.length() == ALL_CIC_CATEGORIES.length();
        }

        /**
         * @param category    the instrument's CIC category (third character of its CIC code), {@code 0} when unknown
         * @param subCategory the fourth character, {@code 0} when unknown
         * @return whether the field applies to such an instrument; an unknown category counts as applicable
         */
        public boolean appliesTo(char category, char subCategory) {
            if (appliesAlways() || category == 0) {
                return true;
            }
            char cat = Character.toUpperCase(category);
            if (cic.indexOf(cat) < 0) {
                return false;
            }
            String subs = cicSub == null ? null : cicSub.get(String.valueOf(cat));
            return subs == null || subs.isEmpty() || subCategory == 0
                    || subs.indexOf(Character.toUpperCase(subCategory)) >= 0;
        }

        /** @return whether a value is one of the field's {@link #values} (letter case ignored) */
        public boolean lists(String value) {
            return values != null && values.stream().anyMatch(v -> v.equalsIgnoreCase(value));
        }
    }

    /** What a file is made for: a regulation or recipient with its own mandatory fields. */
    public static final class Profile {
        public String code;
        public String display;
    }

    /** The CIC categories: 0-9 and A-F. */
    public static final String ALL_CIC_CATEGORIES = "0123456789ABCDEF";

    /** A template. */
    public static final class Template {
        public String template;
        public String version;
        public List<Field> fields;
        /** The profiles of this version; the first is the template's main one */
        public List<Profile> profiles;
        /** The field naming an instrument in messages (TPT: its identification code), or {@code null} */
        public String label;
        private transient Map<String, Field> byCode;
        private transient Map<String, Field> byNum;
        private transient Map<String, Field> byHeader;

        public Optional<Field> field(String code) {
            if (byCode == null) {
                byCode = fields.stream().collect(Collectors.toMap(f -> f.code, Function.identity(), (a, b) -> a));
            }
            return Optional.ofNullable(byCode.get(code));
        }

        /** @return the field with a number ({@code 12}, {@code 8b}) */
        public Optional<Field> byNum(String num) {
            if (byNum == null) {
                byNum = fields.stream().filter(f -> f.num != null)
                        .collect(Collectors.toMap(f -> f.num, Function.identity(), (a, b) -> a));
            }
            return Optional.ofNullable(byNum.get(num));
        }

        /**
         * @return the field a column heading names: its code, its bare number ({@code 12}), a heading that starts
         *         with the number ({@code 12_CIC}), the FundsXML path (TPT), or the code spelled loosely
         *         ({@code 12 - CIC code of the instrument}, {@code 0012_CIC_code_of_the_instrument})
         */
        public Optional<Field> matchHeader(String heading) {
            if (heading == null || heading.isBlank()) {
                return Optional.empty();
            }
            String h = heading.strip();
            Optional<Field> exact = field(h);
            if (exact.isPresent()) {
                return exact;
            }
            if (byHeader == null) {
                Map<String, Field> index = new java.util.HashMap<>();
                java.util.Set<String> ambiguous = new java.util.HashSet<>();
                for (Field f : fields) {
                    for (String key : new String[] {loose(f.code), loose(f.code.replaceFirst("^\\d+[A-Za-z]?[_\\s.:-]+", "")),
                            f.path == null ? "" : "path:" + f.path.replaceAll("\\s+", "").toLowerCase(java.util.Locale.ROOT)}) {
                        if (!key.isEmpty() && !key.equals("path:")) {
                            Field previous = index.putIfAbsent(key, f);
                            if (previous != null && previous != f) {
                                ambiguous.add(key);
                            }
                        }
                    }
                }
                index.keySet().removeAll(ambiguous);
                byHeader = index;
            }
            Optional<Field> number = byNum(h);
            if (number.isPresent()) {
                return number;
            }
            int underscore = h.indexOf('_');
            if (underscore > 0 && "TPT".equals(template)) {
                Optional<Field> prefix = byNum(h.substring(0, underscore));
                if (prefix.isPresent()) {
                    return prefix;
                }
            }
            Field path = byHeader.get("path:" + h.replaceAll("\\s+", "").toLowerCase(java.util.Locale.ROOT));
            if (path != null) {
                return Optional.of(path);
            }
            String key = loose(h);
            // a bare number is never a label: "7" must not match a field called "…_7"
            return key.chars().anyMatch(Character::isLetter) ? Optional.ofNullable(byHeader.get(key)) : Optional.empty();
        }

        /** @return the profile with a code, or empty */
        public Optional<Profile> profile(String code) {
            return profiles == null ? Optional.empty() : profiles.stream().filter(p -> p.code.equals(code)).findFirst();
        }

        /** @return the profile codes of this version, the main one first */
        public List<String> profileCodes() {
            return profiles == null ? List.of() : profiles.stream().map(p -> p.code).toList();
        }

        /** @return the code of the version field ({@code 00001_EMT_Version}) */
        public String versionField() {
            return fields.stream().filter(f -> "version".equals(f.type)).map(f -> f.code).findFirst().orElse("");
        }

        /** @return whether a file's version value names this template's version ({@code V7.0}, {@code V7}) */
        public boolean matchesVersion(String value) {
            String wanted = normalize(value);
            List<String> values = field(versionField()).map(f -> f.values == null ? List.of(version) : f.values)
                    .orElse(List.of(version));
            if (values.stream().anyMatch(v -> normalize(v).equals(wanted))) {
                return true;
            }
            // "7.0", "TPT V7.0", "V7.0_20241125": the version number in the value
            String number = versionNumber(value);
            return number != null && values.stream().anyMatch(v -> number.equals(versionNumber(v)));
        }

        /** @return {@code "TPT V8.0"} */
        public String title() {
            return template + " " + version;
        }
    }

    /** Letters and digits only, lower case, leading zeros dropped: how a column heading is compared. */
    static String loose(String text) {
        StringBuilder key = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = Character.toLowerCase(text.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                key.append(c);
            }
        }
        int start = 0;
        while (start < key.length() - 1 && key.charAt(start) == '0') {
            start++;
        }
        return key.substring(start);
    }

    /**
     * {@code " v7.0 "}, {@code "V7"} and {@code "V7.0 (official) dated 25 November 2024"} (how the TPT
     * specification spells it) are the same version.
     */
    private static final java.util.regex.Pattern V_NUMBER = java.util.regex.Pattern.compile("V\\s*(\\d{1,9}(?:\\.\\d{1,9})*)");
    private static final java.util.regex.Pattern BARE_NUMBER = java.util.regex.Pattern.compile("\\d{1,9}(?:\\.\\d{1,9})*");

    /**
     * @return the version number a value names ({@code "TPT V7.0"}, {@code "v7"}, {@code "7.0"} → {@code "7"}), trailing
     *         {@code .0} dropped, or {@code null}: the first number after a V, else a value that is only a number
     */
    static String versionNumber(String value) {
        String text = value == null ? "" : value.strip().toUpperCase(java.util.Locale.ROOT);
        java.util.regex.Matcher m = V_NUMBER.matcher(text);
        String number = m.find() ? m.group(1) : BARE_NUMBER.matcher(text).matches() ? text : null;
        if (number == null) {
            return null;
        }
        while (number.endsWith(".0")) {
            number = number.substring(0, number.length() - 2);
        }
        return number;
    }

    static String normalize(String version) {
        String text = version == null ? "" : version.strip().toUpperCase(java.util.Locale.ROOT);
        int end = 0;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end)) && text.charAt(end) != '(') {
            end++;
        }
        text = text.substring(0, end);
        while (text.endsWith(".0")) {
            text = text.substring(0, text.length() - 2);
        }
        return text;
    }

    private static final class Catalog {
        String source;
        List<Template> templates;
    }

    private static volatile List<Template> templates;

    private FinDatExTemplates() {
    }

    /** @return EMT, EET, EPT and TPT (each version, oldest first) */
    public static List<Template> all() {
        if (templates == null) {
            try (InputStream in = FinDatExTemplates.class.getResourceAsStream("/plugins/findatex/templates.json")) {
                if (in == null) {
                    throw new IOException("plugins/findatex/templates.json is missing");
                }
                Catalog catalog = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Catalog.class);
                templates = List.copyOf(catalog.templates);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return templates;
    }

    /** @return the templates whose version field is {@code code} (several versions of one template), oldest first */
    public static List<Template> byVersionField(String code) {
        return all().stream().filter(t -> t.versionField().equals(code)).toList();
    }

    /**
     * @return of templates sharing a version field (oldest first), the one whose version a file names; for another
     *         version number the newest not above it, else the oldest (a TPT V6 file is closer to V7 than to V8,
     *         which made LEIs mandatory in 115/119/140 and dropped their type columns); the newest when the value
     *         names no version (the check then reports the version)
     */
    public static Template forVersion(List<Template> candidates, String value) {
        Template named = candidates.stream().filter(t -> t.matchesVersion(value)).findFirst().orElse(null);
        if (named != null) {
            return named;
        }
        String number = versionNumber(value);
        if (number == null) {
            return candidates.getLast();
        }
        Template below = null;
        for (Template candidate : candidates) {
            String own = versionNumber(candidate.version);
            if (own != null && compareVersions(own, number) <= 0) {
                below = candidate;
            }
        }
        return below != null ? below : candidates.getFirst();
    }

    /** Compares dotted version numbers part by part ({@code 6} &lt; {@code 7} &lt; {@code 7.1} &lt; {@code 8}). */
    static int compareVersions(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long p = i < x.length ? Long.parseLong(x[i]) : 0;
            long q = i < y.length ? Long.parseLong(y[i]) : 0;
            if (p != q) {
                return Long.compare(p, q);
            }
        }
        return 0;
    }

    /** @return the template names in catalogue order: EMT, EET, EPT, TPT */
    public static List<String> names() {
        return all().stream().map(t -> t.template).distinct().toList();
    }

    /** @return every version of a template, oldest first */
    public static List<Template> versions(String name) {
        return all().stream().filter(t -> t.template.equals(name)).toList();
    }

    /** @return the newest version of a template ({@code EMT}, {@code TPT}) */
    public static Optional<Template> byName(String name) {
        return all().stream().filter(t -> t.template.equals(name)).reduce((first, second) -> second);
    }

    /** @return a template in a given version ({@code TPT}, {@code V7.0}) */
    public static Optional<Template> byName(String name, String version) {
        return all().stream().filter(t -> t.template.equals(name) && t.matchesVersion(version)).findFirst();
    }
}
