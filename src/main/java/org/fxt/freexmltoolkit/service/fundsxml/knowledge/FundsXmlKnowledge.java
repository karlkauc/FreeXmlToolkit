package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * Answers questions from a FundsXML knowledge pack (github.com/fundsxml/knowledge): find the element for a
 * value, describe a place in the document, map FinDatEx datapoints to elements. The same lookups as
 * {@code fundsxml_knowledge/lookup.py} of that repository, so both servers give the same answers; keep them in
 * step. Read-only and thread-safe after construction; results are small JSON objects.
 */
public final class FundsXmlKnowledge {

    static final String ROOT = "/FundsXML4";
    static final int MAX_CHILDREN = 200;
    static final int MAX_ENUM = 150;
    static final int MAX_RESULTS = 50;
    static final int MAX_CHILD_VALUES = 40;
    static final int MAX_FIELD_VALUES = 60;
    static final int MAX_SIMILAR = 10;
    static final int MAX_NAMED = 5;
    static final int MAX_MEANING = 40;

    /** What people call a template → the template id in the pack. */
    private static final Map<String, String> TEMPLATE_ALIASES = Map.ofEntries(
            Map.entry("emt", "EMT"), Map.entry("mifid", "EMT"), Map.entry("eet", "EET"), Map.entry("esg", "EET"),
            Map.entry("sfdr", "EET"), Map.entry("tpt", "TPT"), Map.entry("sii", "TPT"), Map.entry("solvency", "TPT"),
            Map.entry("solvencyii", "TPT"), Map.entry("solvency2", "TPT"), Map.entry("ept", "EPT"),
            Map.entry("priips", "EPT"), Map.entry("cept", "EPT"), Map.entry("eft", "EFT"), Map.entry("kiid", "KIID"),
            Map.entry("emir", "EMIR"), Map.entry("priips-kid", "PRIIPs-KID"), Map.entry("kid", "PRIIPs-KID"));

    /** Places where the core model is repeated; a path through them is a second choice. */
    private static final List<String> DETOURS = List.of("/Subfunds/", "/Segments/", "/Benchmarks/",
            "/PositionsDecomposed/", "/ShareClass/Portfolios/", "/Underlyings/", "/RegulatoryReportings/",
            "/CountrySpecificData/");

    private static final Set<String> STOPWORDS = Set.of(("a an and are as at be by for from has have in is it its "
            + "of on or the this to was with which der die das den dem des ein eine einer eines und oder ist sind von "
            + "vom zu zum zur im mit für auf bei als").split(" "));

    private static final Pattern CAMEL_1 = Pattern.compile("([a-z0-9])([A-Z])");
    private static final Pattern CAMEL_2 = Pattern.compile("([A-Z]+)([A-Z][a-z])");
    private static final Pattern NON_WORD = Pattern.compile("[^0-9A-Za-zÀ-ÿ]+");
    private static final Pattern POSITION = Pattern.compile("\\[\\d+]$");
    private static final Pattern DIGITS = Pattern.compile("\\d+");

    private record IndexEntry(String decl, String lowerName, Set<String> nameWords, Set<String> docWords) {
    }

    private record Scored(double score, String decl, String canonical) {
    }

    private final JsonObject pack;
    private final String version;
    private final JsonObject elements;
    private final JsonObject types;
    private final Map<String, List<String>> byPath = new LinkedHashMap<>();
    private final Map<String, List<String>> pathsOf = new HashMap<>();
    private final Map<String, String> canonical = new HashMap<>();
    private final Set<String> recursive = new HashSet<>();
    private final List<JsonObject> fields = new ArrayList<>();
    private final Map<String, List<JsonObject>> fieldsAt = new HashMap<>();
    private final List<JsonObject> templates = new ArrayList<>();
    /** Curated core sources of template datapoints, by template + lower-case code and by core path. */
    private final Map<String, List<JsonObject>> sourcesOf = new HashMap<>();
    private final Map<String, List<JsonObject>> derivedFrom = new HashMap<>();
    private final Map<String, Set<String>> codesOf = new HashMap<>();
    private final Map<String, List<String>> synonyms = new HashMap<>();
    private final List<IndexEntry> index = new ArrayList<>();
    private final Map<String, Double> idf = new HashMap<>();
    private final double idfMax;

    public FundsXmlKnowledge(JsonObject pack) {
        this.pack = pack;
        this.version = pack.get("schema_version").getAsString();
        this.elements = pack.getAsJsonObject("elements");
        this.types = pack.getAsJsonObject("types");
        for (JsonElement row : pack.getAsJsonArray("paths")) {
            String path = row.getAsJsonArray().get(0).getAsString();
            String decl = row.getAsJsonArray().get(1).getAsString();
            byPath.computeIfAbsent(path, k -> new ArrayList<>()).add(decl);
            pathsOf.computeIfAbsent(decl, k -> new ArrayList<>()).add(path);
        }
        pathsOf.forEach((decl, paths) -> canonical.put(decl, paths.stream()
                .min(Comparator.comparingInt(FundsXmlKnowledge::detour)
                        .thenComparingInt(FundsXmlKnowledge::depth).thenComparing(Comparator.naturalOrder()))
                .orElseThrow()));
        if (pack.has("recursive_paths")) {
            pack.getAsJsonArray("recursive_paths").forEach(p -> recursive.add(p.getAsString()));
        }
        for (JsonElement f : pack.getAsJsonArray("fields")) {
            JsonObject field = f.getAsJsonObject();
            fields.add(field);
            fieldsAt.computeIfAbsent(str(field, "path"), k -> new ArrayList<>()).add(field);
        }
        pack.getAsJsonArray("templates").forEach(t -> templates.add(t.getAsJsonObject()));
        for (JsonObject f : fields) {
            codesOf.computeIfAbsent(str(f, "template") + "\u0000" + str(f, "version"), k -> new HashSet<>())
                    .add(str(f, "code").toLowerCase(Locale.ROOT));
        }
        if (pack.has("sources")) {
            for (JsonElement e : pack.getAsJsonArray("sources")) {
                JsonObject s = e.getAsJsonObject();
                for (JsonElement c : s.getAsJsonArray("codes")) {
                    sourcesOf.computeIfAbsent(str(s, "template") + "\u0000" + c.getAsString().toLowerCase(Locale.ROOT),
                            k -> new ArrayList<>()).add(s);
                }
                for (JsonElement p : s.getAsJsonArray("paths")) {
                    derivedFrom.computeIfAbsent(p.getAsString(), k -> new ArrayList<>()).add(s);
                }
            }
        }
        // curated search synonyms: a query word -> words of element names and documentation
        JsonObject synonymMap = Objects.requireNonNullElseGet(obj(pack, "synonyms"), JsonObject::new);
        synonymMap.entrySet().forEach(x -> {
            List<String> alternatives = new ArrayList<>();
            x.getValue().getAsJsonArray().forEach(a -> alternatives.add(a.getAsString()));
            synonyms.put(x.getKey(), alternatives);
        });
        // search index per declaration: name words, documentation words (en, de), and word rarity
        Map<String, Integer> df = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : elements.entrySet()) {
            String decl = entry.getKey();
            if (!pathsOf.containsKey(decl)) {
                continue; // declared but not reachable from the root
            }
            JsonObject e = entry.getValue().getAsJsonObject();
            JsonObject doc = obj(e, "doc");
            Set<String> nameWords = new LinkedHashSet<>(words(str(e, "name")));
            Set<String> docWords = new LinkedHashSet<>(words(Objects.requireNonNullElse(str(doc, "en"), "")));
            docWords.addAll(words(Objects.requireNonNullElse(str(doc, "de"), "")));
            index.add(new IndexEntry(decl, str(e, "name").toLowerCase(Locale.ROOT), nameWords, docWords));
            Set<String> all = new HashSet<>(nameWords);
            all.addAll(docWords);
            all.forEach(w -> df.merge(w, 1, Integer::sum));
        }
        int n = index.size();
        df.forEach((w, c) -> idf.put(w, Math.log((n + 1) / (c + 0.5))));
        idfMax = Math.log(n + 1);
    }

    /** Reads a pack ({@code .json} or {@code .json.gz}). */
    public static FundsXmlKnowledge load(Path file) throws IOException {
        try (InputStream raw = Files.newInputStream(file);
             InputStream in = file.getFileName().toString().endsWith(".gz") ? new GZIPInputStream(raw, 1 << 16) : raw;
             Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return new FundsXmlKnowledge(JsonParser.parseReader(reader).getAsJsonObject());
        }
    }

    public String version() {
        return version;
    }

    // ------------------------------------------------------------------ helpers

    static List<String> words(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        String t = CAMEL_1.matcher(text).replaceAll("$1 $2");
        t = CAMEL_2.matcher(t).replaceAll("$1 $2");
        // ä, ö, ü, ß as ae, oe, ue, ss, as the German documentation of older schema versions writes them
        t = t.toLowerCase(Locale.ROOT).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss");
        List<String> out = new ArrayList<>();
        for (String w : NON_WORD.split(t)) {
            if (!w.isEmpty()) {
                out.add(w);
            }
        }
        return out;
    }

    private static int detour(String path) {
        int n = 0;
        for (String d : DETOURS) {
            if (path.contains(d)) {
                n++;
            }
        }
        return n;
    }

    private static int depth(String path) {
        int n = 0;
        for (int i = 0; i < path.length(); i++) {
            if (path.charAt(i) == '/') {
                n++;
            }
        }
        return n;
    }

    private static String clip(String text, int n) {
        if (text == null || text.length() <= n) {
            return text;
        }
        return text.substring(0, n - 1).stripTrailing() + "…";
    }

    static int compareVersions(String a, String b) {
        String[] x = a.split("[._]");
        String[] y = b.split("[._]");
        for (int i = 0; i < Math.min(x.length, y.length); i++) {
            boolean nx = DIGITS.matcher(x[i]).matches();
            boolean ny = DIGITS.matcher(y[i]).matches();
            int c = nx && ny ? Long.compare(Long.parseLong(x[i]), Long.parseLong(y[i]))
                    : nx != ny ? (nx ? -1 : 1) : x[i].compareTo(y[i]);
            if (c != 0) {
                return c;
            }
        }
        return Integer.compare(x.length, y.length);
    }

    private static String str(JsonObject o, String key) {
        if (o == null) {
            return null;
        }
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.isJsonPrimitive() ? e.getAsString() : e.toString();
    }

    private static JsonObject obj(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static JsonArray arr(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    private static boolean truthy(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        if (e == null || e.isJsonNull()) {
            return false;
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) {
            return e.getAsBoolean();
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            return !e.getAsString().isEmpty();
        }
        return !(e.isJsonArray() && e.getAsJsonArray().isEmpty()) && !(e.isJsonObject() && e.getAsJsonObject().isEmpty());
    }

    /** Adds a value unless it is null, an empty array or an empty object (as the Python lookups drop them). */
    private static void put(JsonObject out, String key, Object value) {
        JsonElement e = toJson(value);
        if (e == null || e.isJsonNull() || e.isJsonArray() && e.getAsJsonArray().isEmpty()
                || e.isJsonObject() && e.getAsJsonObject().isEmpty()) {
            return;
        }
        out.add(key, e);
    }

    private static JsonElement toJson(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof JsonElement e) {
            return e;
        }
        if (value instanceof String s) {
            return new JsonPrimitive(s);
        }
        if (value instanceof Number n) {
            return new JsonPrimitive(n);
        }
        if (value instanceof Boolean b) {
            return new JsonPrimitive(b);
        }
        if (value instanceof Iterable<?> it) {
            JsonArray a = new JsonArray();
            it.forEach(v -> a.add(Objects.requireNonNullElse(toJson(v), JsonNull.INSTANCE)));
            return a;
        }
        throw new IllegalArgumentException(value.getClass().getName());
    }

    private JsonObject element(String decl) {
        return elements.getAsJsonObject(decl);
    }

    private JsonObject type(String name) {
        return name == null ? null : obj(types, name);
    }

    /** The canonical place of a declaration: the main structure before its secondary copies. */
    String shortestPath(String decl) {
        return canonical.get(decl);
    }

    private String doc(JsonObject node, String lang, int n) {
        JsonObject doc = obj(node, "doc");
        String text = str(doc, lang);
        if (text == null || text.isEmpty()) {
            text = str(doc, "en");
        }
        return n > 0 ? clip(text, n) : text;
    }

    private String since(JsonObject e) {
        String s = str(e, "since");
        return s != null ? s : str(type(str(e, "type")), "since");
    }

    private JsonElement deprecated(JsonObject e) {
        JsonElement d = e.get("deprecated");
        return d == null || d.isJsonNull() ? null : d;
    }

    private JsonObject typeSummary(String typeName) {
        JsonObject out = new JsonObject();
        if (typeName == null) {
            return out;
        }
        if (typeName.startsWith("xs:") || typeName.startsWith("ds:")) {
            out.addProperty("type", typeName);
            return out;
        }
        JsonObject t = type(typeName);
        putTruthy(out, "type", truthy(t, "anonymous") ? null : typeName);
        putTruthy(out, "content", str(t, "kind"));
        if ("simple".equals(str(t, "kind"))) {
            String base = str(t, "builtin_base");
            putTruthy(out, "builtin_base", base != null && !base.isEmpty() ? base : str(t, "base"));
        } else if (truthy(t, "text")) {
            putTruthy(out, "text_type", str(t, "text"));
        }
        return out;
    }

    private static void putTruthy(JsonObject out, String key, String value) {
        if (value != null && !value.isEmpty()) {
            out.addProperty(key, value);
        }
    }

    /** Accepts /FundsXML4/a/b, a/b, prefixes (fx:a) and positions (a[2]). */
    static String normalisePath(String path) {
        List<String> parts = new ArrayList<>();
        for (String p : path.strip().split("/")) {
            if (p.isEmpty()) {
                continue;
            }
            String local = p.substring(p.lastIndexOf(':') + 1);
            parts.add(POSITION.matcher(local).replaceAll(""));
        }
        if (!parts.isEmpty() && parts.get(0).equals("FundsXML4")) {
            parts.remove(0);
        }
        return parts.isEmpty() ? ROOT : ROOT + "/" + String.join("/", parts);
    }

    /** Full paths for a full path or a unique-enough suffix such as Position/Future/InitialMargin. */
    List<String> resolve(String path) {
        String p = normalisePath(path);
        if (byPath.containsKey(p)) {
            return List.of(p);
        }
        String suffix = "/" + p.substring(ROOT.length() + 1);
        return byPath.keySet().stream().filter(x -> x.endsWith(suffix))
                .sorted(Comparator.comparingInt(FundsXmlKnowledge::depth).thenComparing(Comparator.naturalOrder()))
                .toList();
    }

    // -------------------------------------------------------------------- tools

    /** Which version, which top-level blocks, which templates in which versions. */
    public JsonObject overview() {
        JsonObject out = new JsonObject();
        out.addProperty("schema_version", version);
        put(out, "source", pack.get("source"));
        put(out, "counts", pack.get("counts"));
        List<String> top = new ArrayList<>();
        for (JsonElement c : arr(type(str(element("FundsXML4"), "type")), "children")) {
            top.add(str(element(c.getAsString()), "name"));
        }
        put(out, "top_level", top);
        JsonArray ts = new JsonArray();
        for (JsonObject t : templates) {
            JsonObject o = new JsonObject();
            for (String k : List.of("template", "version", "container", "fields")) {
                JsonElement v = t.get(k);
                if (v != null && !v.isJsonNull() && !(v.isJsonPrimitive() && v.getAsString().isEmpty())) {
                    o.add(k, v);
                }
            }
            ts.add(o);
        }
        out.add("templates", ts);
        put(out, "versions_with_new_elements", new ArrayList<>(obj(obj(pack, "changes"), "since").keySet()));
        return out;
    }

    /**
     * Ranks declarations by rare query words in the name (strong) and documentation (weaker). Declarations with
     * the same name and documentation (the same field in several template versions or contexts) are returned
     * once, with how many places there are.
     */
    public JsonObject findElement(String query, String lang, String under, int limit) {
        int max = Math.max(1, Math.min(limit, MAX_RESULTS));
        List<String> qWords = words(query).stream().filter(w -> !STOPWORDS.contains(w)).toList();
        if (qWords.isEmpty()) {
            qWords = words(query);
        }
        JsonObject out = new JsonObject();
        out.addProperty("query", query);
        if (qWords.isEmpty()) {
            out.add("results", new JsonArray());
            out.addProperty("total", 0);
            return out;
        }
        String qJoin = String.join("", qWords);
        String underPrefix = under == null || under.isBlank() ? null : normalisePath(under);
        // each query word with its synonyms: the group counts once, with the best match, and more when several
        // of its words match (Rücknahmepreis: redemption and price); weighted by the rarity of the word or, when
        // the schema does not use it, of its most common synonym
        List<List<String>> qGroups = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        for (String w : qWords) {
            List<String> group = new ArrayList<>(List.of(w));
            synonyms.getOrDefault(w, List.of()).stream().filter(a -> !a.equals(w)).forEach(group::add);
            qGroups.add(group);
            weights.add(idf.containsKey(w) ? idf.get(w) : group.stream().skip(1).filter(idf::containsKey)
                    .mapToDouble(idf::get).min().orElse(idfMax));
        }
        double totalWeight = weights.stream().mapToDouble(Double::doubleValue).sum();
        List<Scored> scored = new ArrayList<>();
        for (IndexEntry entry : index) {
            if (underPrefix != null && pathsOf.get(entry.decl()).stream()
                    .noneMatch(p -> p.equals(underPrefix) || p.startsWith(underPrefix + "/"))) {
                continue;
            }
            double score = 0;
            double covered = 0;
            for (int g = 0; g < qGroups.size(); g++) {
                int best = 0;
                int matched = 0;
                for (String w : qGroups.get(g)) {
                    int m = match(w, entry);
                    if (m > 0) {
                        best = Math.max(best, m);
                        matched++;
                    }
                }
                if (matched > 0) {
                    double weight = weights.get(g);
                    score += (best + 0.5 * (matched - 1)) * weight;
                    covered += weight;
                }
            }
            if (score == 0) {
                continue;
            }
            score *= Math.pow(covered / totalWeight, 2);
            if (entry.lowerName().equals(qJoin)) {
                score *= 2;
            }
            String canon = shortestPath(entry.decl());
            score *= Math.pow(0.8, detour(canon));
            if (truthy(element(entry.decl()), "deprecated")) {
                score *= 0.5;
            }
            scored.add(new Scored(score, entry.decl(), canon));
        }
        scored.sort(Comparator.comparingDouble((Scored s) -> -s.score())
                .thenComparingInt(s -> depth(s.canonical())).thenComparing(Scored::decl));
        Map<List<String>, List<Scored>> groups = new LinkedHashMap<>();
        for (Scored s : scored) {
            JsonObject e = element(s.decl());
            List<String> key = List.of(str(e, "name"), Objects.requireNonNullElse(str(obj(e, "doc"), "en"), ""));
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(s);
        }
        JsonArray results = new JsonArray();
        for (List<Scored> members : groups.values()) {
            if (results.size() >= max) {
                break;
            }
            Scored first = members.get(0);
            JsonObject e = element(first.decl());
            JsonObject r = new JsonObject();
            r.addProperty("name", str(e, "name"));
            r.addProperty("path", first.canonical());
            r.addProperty("places", members.stream().mapToInt(m -> pathsOf.get(m.decl()).size()).sum());
            typeSummary(str(e, "type")).entrySet().forEach(x -> r.add(x.getKey(), x.getValue()));
            put(r, "doc", doc(e, lang, 160));
            put(r, "since", since(e));
            put(r, "deprecated", deprecated(e));
            if (members.size() > 1) {
                put(r, "same_field_elsewhere", members.subList(1, Math.min(6, members.size())).stream()
                        .map(Scored::canonical).toList());
            } else if (r.get("places").getAsInt() > 1) {
                r.add("other_places", toJson(pathsOf.get(first.decl()).stream()
                        .filter(p -> !p.equals(first.canonical()))
                        .sorted(Comparator.comparingInt(FundsXmlKnowledge::detour)
                                .thenComparingInt(FundsXmlKnowledge::depth).thenComparing(Comparator.naturalOrder()))
                        .limit(5).toList()));
            }
            TreeSet<String> codes = new TreeSet<>();
            for (Scored m : members) {
                for (String p : pathsOf.get(m.decl())) {
                    for (JsonObject f : fieldsAt.getOrDefault(p, List.of())) {
                        if ("field".equals(str(f, "kind"))) {
                            codes.add((str(f, "template") + " " + str(f, "version") + " " + str(f, "code")).strip());
                        }
                    }
                }
            }
            put(r, "datapoints", codes.stream().limit(10).toList());
            results.add(r);
        }
        out.addProperty("schema_version", version);
        out.addProperty("total", groups.size());
        out.add("results", results);
        return out;
    }

    /** How a query word matches a declaration: 3 a name word, 2 the start of one, 1 a documentation word. */
    private static int match(String w, IndexEntry entry) {
        if (entry.nameWords().contains(w)) {
            return 3;
        }
        if (w.length() > 3 && entry.nameWords().stream()
                .anyMatch(n -> n.startsWith(w) || w.startsWith(n) && n.length() > 3)) {
            return 2;
        }
        return entry.docWords().contains(w) ? 1 : 0;
    }

    /** Whether the search can find anything for a word (as {@link #words} writes it). */
    boolean knows(String word) {
        return idf.containsKey(word) || synonyms.containsKey(word);
    }

    /** The names of the elements declared below {@code path}. */
    List<String> childNames(String path) {
        List<String> names = new ArrayList<>();
        for (String decl : byPath.getOrDefault(path, List.of())) {
            arr(type(str(element(decl), "type")), "children").forEach(c -> names.add(str(element(c.getAsString()),
                    "name")));
        }
        return names.stream().distinct().toList();
    }

    /** Every path of the declarations at {@code path}, in the order of the pack. */
    List<String> placesOf(String path) {
        return byPath.getOrDefault(path, List.of()).stream().flatMap(d -> pathsOf.get(d).stream()).distinct().toList();
    }

    /** What is allowed at a path (or one of its attributes). */
    public JsonObject describe(String path, String attribute, String lang) {
        String p = path.strip();
        int slash = p.lastIndexOf('/');
        if (p.substring(slash + 1).startsWith("@")) {
            attribute = p.substring(slash + 2);
            p = slash > 0 ? p.substring(0, slash) : ROOT;
        }
        List<String> matches = resolve(p);
        String guessed = null;
        if (matches.isEmpty()) {
            // a guessed path: if the declared paths most like it are all the same element, describe that one
            Similar similar = similarPaths(p);
            if (!similar.close() || similar.paths().stream().map(byPath::get).distinct().count() > 1) {
                return notFound(p, similar.paths());
            }
            matches = similar.paths();
            guessed = normalisePath(p);
        }
        if (matches.size() > 1 && matches.stream().map(byPath::get).distinct().count() > 1) {
            JsonObject out = new JsonObject();
            out.addProperty("found", false);
            out.addProperty("ambiguous", true);
            out.addProperty("schema_version", version);
            out.addProperty("message", matches.size() + " paths with different declarations end with this suffix; "
                    + "give more of the path");
            put(out, "candidates", matches.subList(0, Math.min(20, matches.size())));
            out.addProperty("total", matches.size());
            return out;
        }
        String full = matches.size() == 1 || guessed != null ? matches.get(0)
                : shortestPath(byPath.get(matches.get(0)).get(0));
        List<String> decls = byPath.get(full);
        JsonObject out = new JsonObject();
        out.addProperty("found", true);
        out.addProperty("schema_version", version);
        out.addProperty("path", full);
        if (guessed != null) {
            out.addProperty("requested_path", guessed);
            out.addProperty("resolved",
                    "nothing is declared at the requested path; this is the element whose path is most like it");
        }
        if (decls.size() > 1) {
            out.addProperty("note", "the same name is declared in more than one choice branch; all are described");
        }
        List<JsonObject> descs = new ArrayList<>();
        for (String d : decls) {
            descs.add(describeDecl(full, d, attribute, lang));
        }
        if (descs.size() == 1) {
            descs.get(0).entrySet().forEach(x -> out.add(x.getKey(), x.getValue()));
        } else {
            put(out, "declarations", descs);
        }
        return out;
    }

    private JsonObject describeDecl(String path, String decl, String attribute, String lang) {
        JsonObject e = element(decl);
        JsonObject t = type(str(e, "type"));
        JsonObject out = new JsonObject();
        if (attribute != null && !attribute.isBlank()) {
            for (JsonElement ae : arr(t, "attributes")) {
                JsonObject a = ae.getAsJsonObject();
                if (attribute.equals(str(a, "name"))) {
                    out.addProperty("kind", "attribute");
                    out.addProperty("element", str(e, "name"));
                    out.addProperty("name", str(a, "name"));
                    put(out, "use", str(a, "use"));
                    simpleDetails(str(a, "type")).entrySet().forEach(x -> out.add(x.getKey(), x.getValue()));
                    put(out, "doc", doc(a, lang, 0));
                    for (String k : List.of("default", "fixed", "since", "deprecated")) {
                        put(out, k, a.get(k));
                    }
                    return out;
                }
            }
            out.addProperty("kind", "attribute");
            out.addProperty("error", str(e, "name") + " has no attribute " + attribute);
            List<String> names = new ArrayList<>();
            arr(t, "attributes").forEach(a -> names.add(str(a.getAsJsonObject(), "name")));
            out.add("attributes", toJson(names));
            return out;
        }
        out.addProperty("kind", "element");
        out.addProperty("name", str(e, "name"));
        out.addProperty("declaration", decl);
        put(out, "module", str(e, "module"));
        typeSummary(str(e, "type")).entrySet().forEach(x -> out.add(x.getKey(), x.getValue()));
        put(out, "min", e.get("min"));
        put(out, "max", e.get("max"));
        put(out, "required", e.get("required"));
        List<String> choiceWith = new ArrayList<>();
        arr(e, "choice").forEach(c -> {
            if (!c.getAsString().equals(str(e, "name"))) {
                choiceWith.add(c.getAsString());
            }
        });
        put(out, "choice_with", choiceWith);
        put(out, "since", since(e));
        put(out, "deprecated", deprecated(e));
        put(out, "doc", doc(e, lang, 0));
        put(out, "examples", e.get("examples"));
        for (String k : List.of("default", "fixed", "nillable", "identity")) {
            put(out, k, e.get(k));
        }
        String typeName = str(e, "type");
        if (t != null && "simple".equals(str(t, "kind")) || typeName != null && typeName.startsWith("xs:")) {
            simpleDetails(typeName).entrySet().forEach(x -> out.add(x.getKey(), x.getValue()));
        } else if (t != null) {
            if (truthy(t, "text")) {
                simpleDetails(str(t, "text")).entrySet().forEach(x -> out.add("text_" + x.getKey(), x.getValue()));
            }
            String base = str(t, "base");
            if (base != null && !base.isEmpty() && !truthy(type(base), "anonymous")) {
                out.addProperty("base_type", base);
            }
            JsonArray attributes = new JsonArray();
            for (JsonElement ae : arr(t, "attributes")) {
                JsonObject a = ae.getAsJsonObject();
                JsonObject o = new JsonObject();
                putTruthy(o, "name", str(a, "name"));
                putTruthy(o, "use", str(a, "use"));
                putTruthy(o, "type", str(a, "type"));
                putTruthy(o, "doc", doc(a, lang, 160));
                attributes.add(o);
            }
            put(out, "attributes", attributes);
            JsonArray children = arr(t, "children");
            JsonArray kids = new JsonArray();
            for (int i = 0; i < Math.min(children.size(), MAX_CHILDREN); i++) {
                kids.add(child(children.get(i).getAsString(), lang));
            }
            put(out, "children", kids);
            if (children.size() > MAX_CHILDREN) {
                out.addProperty("children_total", children.size());
            }
            put(out, "asserts", t.get("asserts"));
        }
        if (recursive.contains(path)) {
            out.addProperty("recursive", "the type repeats an ancestor; its children are those of the ancestor");
        }
        List<JsonObject> points = new ArrayList<>();
        fieldsAt.getOrDefault(path, List.of()).forEach(f -> points.add(field(f)));
        rangesAbove(path).forEach(f -> points.add(field(f)));
        put(out, "datapoints", points);
        List<String> others = pathsOf.get(decl).stream().filter(x -> !x.equals(path)).toList();
        if (!others.isEmpty()) {
            JsonObject o = new JsonObject();
            o.addProperty("total", others.size());
            o.add("paths", toJson(others.subList(0, Math.min(8, others.size()))));
            out.add("same_declaration_elsewhere", o);
        }
        return out;
    }

    private List<JsonObject> rangesAbove(String path) {
        List<JsonObject> out = new ArrayList<>();
        fieldsAt.forEach((p, fs) -> {
            if (path.startsWith(p + "/")) {
                fs.stream().filter(f -> "range".equals(str(f, "kind"))).forEach(out::add);
            }
        });
        return out;
    }

    private JsonObject child(String decl, String lang) {
        JsonObject c = element(decl);
        JsonObject out = new JsonObject();
        out.addProperty("name", str(c, "name"));
        typeSummary(str(c, "type")).entrySet().forEach(x -> out.add(x.getKey(), x.getValue()));
        out.add("min", Objects.requireNonNullElse(c.get("min"), JsonNull.INSTANCE));
        out.add("max", Objects.requireNonNullElse(c.get("max"), JsonNull.INSTANCE));
        out.add("required", Objects.requireNonNullElse(c.get("required"), JsonNull.INSTANCE));
        put(out, "since", since(c));
        if (truthy(c, "deprecated")) {
            out.addProperty("deprecated", true);
        }
        put(out, "choice", c.get("choice"));
        put(out, "doc", doc(c, lang, 120));
        JsonArray codes = enumeration(c);
        if (!codes.isEmpty() && codes.size() <= MAX_CHILD_VALUES) {
            JsonArray values = new JsonArray();
            JsonObject meanings = new JsonObject();
            codes.forEach(v -> {
                values.add(v.getAsJsonObject().get("value"));
                String m = meaning(truthy(v.getAsJsonObject(), "doc") ? str(obj(v.getAsJsonObject(), "doc"), "en") : null);
                if (m != null && !m.isEmpty()) {
                    meanings.addProperty(str(v.getAsJsonObject(), "value"), m);
                }
            });
            out.add("values", values);
            put(out, "value_meanings", meanings);
        }
        return out;
    }

    /** The codes of an element of simple type or with simple content, else an empty array. */
    private JsonArray enumeration(JsonObject e) {
        JsonObject t = type(str(e, "type"));
        if (t != null && !"simple".equals(str(t, "kind"))) {
            t = type(str(t, "text"));
        }
        return t == null ? new JsonArray() : arr(t, "enumeration");
    }

    private JsonObject simpleDetails(String typeName) {
        JsonObject out = new JsonObject();
        if (typeName == null) {
            return out;
        }
        if (typeName.startsWith("xs:")) {
            out.addProperty("type", typeName);
            return out;
        }
        JsonObject t = type(typeName);
        if (!truthy(t, "anonymous")) {
            out.addProperty("type", typeName);
        }
        String base = str(t, "builtin_base");
        putTruthy(out, "builtin_base", base != null && !base.isEmpty() ? base : str(t, "base"));
        if (truthy(t, "facets")) {
            out.add("facets", t.get("facets"));
        }
        if (truthy(t, "union")) {
            out.add("union", t.get("union"));
        }
        JsonArray enumeration = arr(t, "enumeration");
        if (!enumeration.isEmpty()) {
            JsonArray values = new JsonArray();
            for (int i = 0; i < Math.min(enumeration.size(), MAX_ENUM); i++) {
                JsonObject v = enumeration.get(i).getAsJsonObject();
                JsonObject o = new JsonObject();
                o.add("value", v.get("value"));
                if (truthy(v, "doc")) {
                    put(o, "doc", clip(str(obj(v, "doc"), "en"), 160));
                }
                values.add(o);
            }
            out.add("enumeration", values);
            if (enumeration.size() > MAX_ENUM) {
                out.addProperty("enumeration_total", enumeration.size());
            }
        }
        if (truthy(t, "doc") && !truthy(t, "anonymous")) {
            put(out, "type_doc", clip(str(obj(t, "doc"), "en"), 300));
        }
        return out;
    }

    /** A code's meaning in a few words: its English doc up to the first ';', and before a ':' if it has one. */
    static String meaning(String doc) {
        if (doc == null || doc.isEmpty()) {
            return null;
        }
        return clip(doc.split(";", 2)[0].split(":", 2)[0].strip(), MAX_MEANING);
    }

    private record Similar(boolean close, List<String> paths) {
    }

    /**
     * For a path that does not exist: the declared paths that end in the same element name and contain the most of
     * its other names in the same order, gaps allowed, and of those the ones with the fewest names of their own,
     * shortest first. Names are compared without case, all but the last also with or without a plural s. They are
     * close with at least two names shared, every name of the guess among them, and no more names of their own than
     * shared ones.
     */
    private Similar similarPaths(String path) {
        List<String> names = lowerNames(normalisePath(path));
        if (names.isEmpty()) {
            return new Similar(false, List.of());
        }
        String last = names.get(names.size() - 1);
        List<String> wanted = names.subList(0, names.size() - 1);
        int bestShared = 0;
        int bestOwn = 0;
        List<String> found = new ArrayList<>();
        for (String x : byPath.keySet()) {
            List<String> have = lowerNames(x);
            if (have.isEmpty() || !have.get(have.size() - 1).equals(last)) {
                continue;
            }
            int shared = 1 + inOrder(wanted, have.subList(0, have.size() - 1));
            int own = have.size() - shared;
            if (shared > bestShared || shared == bestShared && own < bestOwn) {
                bestShared = shared;
                bestOwn = own;
                found.clear();
                found.add(x);
            } else if (shared == bestShared && own == bestOwn) {
                found.add(x);
            }
        }
        found.sort(Comparator.comparingInt(FundsXmlKnowledge::depth).thenComparing(Comparator.naturalOrder()));
        return new Similar(bestShared >= 2 && bestShared == names.size() && bestOwn <= bestShared, found);
    }

    private static List<String> lowerNames(String path) {
        String[] parts = path.toLowerCase(Locale.ROOT).split("/");
        return parts.length <= 2 ? List.of() : List.of(java.util.Arrays.copyOfRange(parts, 2, parts.length));
    }

    private static boolean sameName(String a, String b) {
        return a.equals(b) || a.equals(b + "s") || b.equals(a + "s");
    }

    /** How many of {@code wanted} occur in {@code have} in the same order, matched from the end. */
    static int inOrder(List<String> wanted, List<String> have) {
        int n = 0;
        int j = have.size() - 1;
        for (int i = wanted.size() - 1; i >= 0; i--) {
            int k = j;
            while (k >= 0 && !sameName(have.get(k), wanted.get(i))) {
                k--;
            }
            if (k >= 0) {
                n++;
                j = k - 1;
            }
        }
        return n;
    }

    private JsonObject notFound(String path, List<String> similar) {
        String p = normalisePath(path);
        String[] parts = p.split("/");
        String nearest = ROOT;
        for (int i = parts.length; i > 2; i--) {
            // the longest declared start of the path, or the longest start that ends one declared element's paths
            String cand = String.join("/", java.util.Arrays.copyOfRange(parts, 0, i));
            if (byPath.containsKey(cand)) {
                nearest = cand;
                break;
            }
            List<String> found = resolve(cand);
            if (!found.isEmpty() && found.stream().map(byPath::get).distinct().count() == 1) {
                nearest = found.get(0);
                break;
            }
        }
        JsonObject t = type(str(element(byPath.get(nearest).get(0)), "type"));
        List<String> children = new ArrayList<>();
        arr(t, "children").forEach(c -> children.add(str(element(c.getAsString()), "name")));
        Map<List<String>, String> groups = new LinkedHashMap<>(); // one path for each declaration, shortest first
        similar.forEach(m -> groups.putIfAbsent(byPath.get(m), m));
        JsonObject out = new JsonObject();
        out.addProperty("found", false);
        out.addProperty("schema_version", version);
        out.addProperty("path", p);
        out.addProperty("nearest_existing_path", nearest);
        out.add("children_of_nearest", toJson(children));
        put(out, "similar_paths", groups.values().stream().limit(MAX_SIMILAR).toList());
        if (groups.size() > MAX_SIMILAR) {
            out.addProperty("similar_paths_total", groups.size());
        }
        if (groups.isEmpty() && parts.length > 2) {
            put(out, "named_like", namedLike(parts[parts.length - 1]));
        }
        return out;
    }

    /** Elements found by searching for the words of a name that no element has. */
    private JsonArray namedLike(String name) {
        JsonArray out = new JsonArray();
        for (JsonElement r : arr(findElement(name, "en", null, MAX_NAMED), "results")) {
            JsonObject o = new JsonObject();
            for (String k : List.of("name", "path", "deprecated")) {
                if (r.getAsJsonObject().has(k)) {
                    o.add(k, r.getAsJsonObject().get(k));
                }
            }
            out.add(o);
        }
        return out;
    }

    private JsonObject field(JsonObject f) {
        JsonObject out = new JsonObject();
        out.addProperty("template", str(f, "template"));
        out.addProperty("version", str(f, "version"));
        if ("range".equals(str(f, "kind"))) {
            out.addProperty("code", str(f, "code") + "-" + str(f, "to"));
            out.addProperty("range", true);
        } else {
            out.addProperty("code", str(f, "code"));
        }
        putTruthy(out, "label", str(f, "label"));
        out.addProperty("path", str(f, "path"));
        return out;
    }

    /** A datapoint with the core elements it can be generated from. */
    private JsonObject withSources(JsonObject f) {
        JsonObject out = field(f);
        String code = str(f, "code").toLowerCase(Locale.ROOT);
        List<JsonObject> found = sourcesOf.getOrDefault(str(f, "template") + "\u0000" + code, List.of());
        if (found.isEmpty() && code.matches("a\\d+[a-z]?") && !codesOf.getOrDefault(str(f, "template") + "\u0000"
                + str(f, "version"), Set.of()).contains(code.substring(1))) {
            // TPT up to V7 writes A46 for 46
            found = sourcesOf.getOrDefault(str(f, "template") + "\u0000" + code.substring(1), List.of());
        }
        if (!found.isEmpty()) {
            JsonArray sources = new JsonArray();
            for (JsonObject s : found) {
                JsonObject one = new JsonObject();
                one.add("paths", s.get("paths"));
                one.addProperty("how", str(s, "how"));
                sources.add(one);
            }
            out.add("core_sources", sources);
        }
        List<String> decls = byPath.getOrDefault(str(f, "path"), List.of());
        JsonArray codes = decls.isEmpty() ? new JsonArray() : enumeration(element(decls.get(0)));
        if (!codes.isEmpty()) {
            JsonArray values = new JsonArray();
            for (int i = 0; i < Math.min(codes.size(), MAX_FIELD_VALUES); i++) {
                JsonObject v = codes.get(i).getAsJsonObject();
                JsonObject o = new JsonObject();
                o.add("value", v.get("value"));
                if (truthy(v, "doc")) {
                    put(o, "doc", clip(str(obj(v, "doc"), "en"), 80));
                }
                values.add(o);
            }
            out.add("values", values);
            if (codes.size() > MAX_FIELD_VALUES) {
                out.addProperty("values_total", codes.size());
            }
        }
        return out;
    }

    String templateId(String template) {
        String key = template.strip().toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "");
        if (TEMPLATE_ALIASES.containsKey(key)) {
            return TEMPLATE_ALIASES.get(key);
        }
        for (JsonObject t : templates) {
            if (str(t, "template").toLowerCase(Locale.ROOT).equals(key)) {
                return str(t, "template");
            }
        }
        return null;
    }

    private static String stripLeading(String s, char c) {
        int i = 0;
        while (i < s.length() && s.charAt(i) == c) {
            i++;
        }
        return s.substring(i);
    }

    private static Long number(String s) {
        return s != null && DIGITS.matcher(s).matches() && s.length() < 18 ? Long.parseLong(s) : null;
    }

    /** Datapoint → element path (template and code), or element path → datapoints. */
    public JsonObject mapField(String template, String code, String templateVersion, String path) {
        JsonObject out = new JsonObject();
        if (path != null && !path.isBlank()) {
            List<String> matches = resolve(path);
            if (matches.size() != 1) {
                out.addProperty("found", false);
                out.addProperty("message", "path not found or ambiguous");
                out.add("candidates", toJson(matches.subList(0, Math.min(20, matches.size()))));
                return out;
            }
            String full = matches.get(0);
            List<JsonObject> hits = new ArrayList<>(fieldsAt.getOrDefault(full, List.of()));
            hits.addAll(rangesAbove(full));
            String tid = template != null && !template.isBlank() ? templateId(template) : null;
            List<JsonObject> points = hits.stream()
                    .filter(f -> template == null || template.isBlank() || Objects.equals(str(f, "template"), tid))
                    .map(this::field).toList();
            JsonArray derived = new JsonArray();
            for (JsonObject s : derivedFrom.getOrDefault(full, List.of())) {
                if (template == null || template.isBlank() || Objects.equals(str(s, "template"), tid)) {
                    JsonObject one = new JsonObject();
                    one.addProperty("template", str(s, "template"));
                    one.add("codes", s.get("codes"));
                    one.addProperty("how", str(s, "how"));
                    derived.add(one);
                }
            }
            out.addProperty("found", !points.isEmpty() || !derived.isEmpty());
            out.addProperty("schema_version", version);
            out.addProperty("path", full);
            out.add("datapoints", toJson(points));
            if (!derived.isEmpty()) {
                out.add("feeds_datapoints", derived);
            }
            return out;
        }
        if (template == null || template.isBlank()) {
            out.addProperty("error", "give template and code, or path");
            return out;
        }
        String tid = templateId(template);
        List<String> versions = templates.stream().filter(t -> Objects.equals(str(t, "template"), tid))
                .map(t -> str(t, "version")).distinct().sorted(FundsXmlKnowledge::compareVersions).toList();
        if (tid == null || versions.isEmpty()) {
            out.addProperty("error", "unknown template " + template);
            out.add("templates", toJson(new TreeSet<>(templates.stream().map(t -> str(t, "template")).toList())));
            return out;
        }
        String ver = templateVersion == null || templateVersion.isBlank() ? versions.get(versions.size() - 1)
                : templateVersion.strip();
        if (!versions.contains(ver)) {
            // accept "8" for "8.0", "V1.1.3" for "1.1.3"
            String v2 = ver.replaceFirst("^[vV]+", "");
            ver = versions.stream().filter(v -> v.equals(v2) || v.equals(v2 + ".0")).findFirst().orElse(null);
            if (ver == null) {
                out.addProperty("error", tid + " has no version " + templateVersion);
                out.add("versions", toJson(versions));
                return out;
            }
        }
        String v = ver;
        List<JsonObject> inVersion = fields.stream()
                .filter(f -> Objects.equals(str(f, "template"), tid) && Objects.equals(str(f, "version"), v)).toList();
        if (code == null || code.isBlank()) {
            out.addProperty("template", tid);
            out.addProperty("version", v);
            out.add("versions", toJson(versions));
            out.addProperty("datapoints", inVersion.stream().filter(f -> "field".equals(str(f, "kind"))).count());
            out.addProperty("message", "give code to look one up");
            return out;
        }
        String c = code.strip();
        List<JsonObject> exact = inVersion.stream()
                .filter(f -> "field".equals(str(f, "kind")) && str(f, "code").equalsIgnoreCase(c)).toList();
        Long n = number(c);
        if (exact.isEmpty() && n != null) { // "56" vs "A56", "5115" vs "05115"
            String bare = stripLeading(c, '0');
            exact = inVersion.stream().filter(f -> "field".equals(str(f, "kind"))
                    && stripLeading(stripLeading(str(f, "code"), 'A'), '0').equals(bare)).toList();
        }
        List<JsonObject> ranges = new ArrayList<>();
        if (n != null) {
            for (JsonObject f : inVersion) {
                Long from = number(str(f, "code"));
                Long to = number(str(f, "to"));
                if ("range".equals(str(f, "kind")) && from != null && to != null && from <= n && n <= to) {
                    ranges.add(f);
                }
            }
            ranges.sort(Comparator.comparingLong(f -> number(str(f, "to")) - number(str(f, "code"))));
        }
        out.addProperty("template", tid);
        out.addProperty("version", v);
        out.addProperty("code", c);
        out.addProperty("schema_version", version);
        out.addProperty("found", !exact.isEmpty() || !ranges.isEmpty());
        out.add("datapoints", toJson(exact.stream().map(this::withSources).toList()));
        if (!ranges.isEmpty()) {
            out.add("within_ranges", toJson(ranges.subList(0, Math.min(5, ranges.size())).stream().map(this::field)
                    .toList()));
            if (exact.isEmpty()) {
                out.addProperty("note", "the schema documents this datapoint only as part of a group; describe the "
                        + "narrowest range path to see its children");
            }
        }
        if (exact.size() > 1) {
            out.addProperty("note", "the code is documented at more than one element; check the labels");
        }
        if (!out.get("found").getAsBoolean()) {
            List<String> other = fields.stream()
                    .filter(f -> Objects.equals(str(f, "template"), tid) && str(f, "code").equalsIgnoreCase(c))
                    .map(f -> str(f, "version")).distinct().sorted(FundsXmlKnowledge::compareVersions).toList();
            put(out, "found_in_versions", other);
        }
        return out;
    }

    // -------------------------------------------------------------------- guide

    /** A curated modelling rule by id or by words; without topic the list of topics. */
    public JsonObject guide(String topic) {
        List<JsonObject> rules = new ArrayList<>();
        arr(pack, "rules").forEach(r -> rules.add(r.getAsJsonObject()));
        JsonArray topics = new JsonArray();
        for (JsonObject r : rules) {
            JsonObject t = new JsonObject();
            t.addProperty("id", str(r, "id"));
            t.addProperty("title", str(r, "title"));
            topics.add(t);
        }
        JsonObject out = new JsonObject();
        if (rules.isEmpty()) {
            out.addProperty("found", false);
            out.addProperty("schema_version", version);
            out.add("topics", topics);
            out.addProperty("message", "this knowledge pack carries no modelling rules; a newer pack does");
            return out;
        }
        if (topic == null || topic.isBlank()) {
            out.addProperty("schema_version", version);
            out.add("topics", topics);
            out.addProperty("message", "give topic (an id or a few words) to read a rule");
            return out;
        }
        String key = topic.strip().toLowerCase(Locale.ROOT);
        JsonObject hit = rules.stream().filter(r -> key.equals(str(r, "id"))).findFirst().orElse(null);
        List<String> seeAlso = new ArrayList<>();
        if (hit == null) {
            List<String> ws = words(topic).stream().filter(w -> !STOPWORDS.contains(w)).toList();
            List<String> qWords = ws.isEmpty() ? words(topic) : ws;
            record RuleScore(int score, String id) {
            }
            List<RuleScore> scored = new ArrayList<>();
            for (JsonObject r : rules) {
                Set<String> kw = new HashSet<>();
                arr(r, "keywords").forEach(k -> kw.addAll(words(k.getAsString())));
                Set<String> title = new HashSet<>(words(str(r, "title")));
                Set<String> body = new HashSet<>(words(str(r, "text")));
                int score = 0;
                for (String w : qWords) {
                    score += kw.contains(w) ? 3 : title.contains(w) ? 2 : body.contains(w) ? 1 : 0;
                }
                if (score > 0) {
                    scored.add(new RuleScore(score, str(r, "id")));
                }
            }
            scored.sort(Comparator.comparingInt((RuleScore s) -> -s.score()).thenComparing(RuleScore::id));
            if (scored.isEmpty()) {
                out.addProperty("found", false);
                out.addProperty("schema_version", version);
                out.addProperty("topic", topic);
                out.add("topics", topics);
                return out;
            }
            String best = scored.get(0).id();
            hit = rules.stream().filter(r -> best.equals(str(r, "id"))).findFirst().orElseThrow();
            scored.subList(1, Math.min(4, scored.size())).forEach(s -> seeAlso.add(s.id()));
        }
        out.addProperty("found", true);
        out.addProperty("schema_version", version);
        out.addProperty("id", str(hit, "id"));
        out.addProperty("title", str(hit, "title"));
        out.addProperty("text", str(hit, "text"));
        if (truthy(hit, "missing_paths")) {
            out.add("missing_paths", hit.get("missing_paths"));
            out.addProperty("note", "these paths of the rule do not exist in schema version " + version);
        }
        put(out, "see_also", seeAlso);
        return out;
    }

    // ------------------------------------------------------------------ changes

    private static String stripV(String v) {
        return v.strip().replaceFirst("^[vV]+", "");
    }

    /** Elements added in one schema version (default: the newest), or in all versions after {@code since}. */
    public JsonObject changes(String changeVersion, String since, int limit) {
        int max = Math.max(1, Math.min(limit, 500));
        JsonObject index = obj(obj(pack, "changes"), "since");
        List<String> versions = new ArrayList<>(index.keySet());
        List<String> selected;
        if (since != null && !since.isBlank()) {
            String s = stripV(since);
            selected = versions.stream().filter(v -> compareVersions(v, s) > 0).toList();
        } else if (changeVersion != null && !changeVersion.isBlank()) {
            String v = stripV(changeVersion);
            if (!index.has(v)) {
                JsonObject err = new JsonObject();
                err.addProperty("error", "no elements are marked @since " + changeVersion);
                err.add("versions", toJson(versions));
                return err;
            }
            selected = List.of(v);
        } else {
            selected = versions.isEmpty() ? List.of() : List.of(versions.get(versions.size() - 1));
        }
        Map<String, JsonObject> changelog = new HashMap<>();
        arr(obj(pack, "changes"), "changelog").forEach(c -> changelog.put(str(c.getAsJsonObject(), "version"),
                c.getAsJsonObject()));
        JsonArray outVersions = new JsonArray();
        for (String v : selected) {
            List<JsonObject> added = new ArrayList<>();
            for (JsonElement d : arr(obj(index, v), "elements")) {
                String decl = d.getAsString();
                if (!pathsOf.containsKey(decl)) {
                    continue;
                }
                JsonObject e = element(decl);
                JsonObject a = new JsonObject();
                a.addProperty("name", str(e, "name"));
                a.addProperty("path", shortestPath(decl));
                if (truthy(e, "doc")) {
                    put(a, "doc", doc(e, "en", 160));
                }
                added.add(a);
            }
            added.sort(Comparator.comparing(a -> str(a, "path")));
            JsonObject entry = new JsonObject();
            entry.addProperty("version", v);
            entry.addProperty("elements_total", added.size());
            entry.add("elements", toJson(added.subList(0, Math.min(max, added.size()))));
            entry.addProperty("types_total", arr(obj(index, v), "types").size());
            JsonObject c = changelog.get(v);
            if (c != null) {
                entry.add("changelog", c.get("sections"));
                if (truthy(c, "status")) {
                    entry.addProperty("status", str(c, "status"));
                }
            }
            outVersions.add(entry);
        }
        List<JsonObject> deprecated = new ArrayList<>();
        for (JsonElement d : arr(obj(obj(pack, "changes"), "deprecated"), "elements")) {
            String decl = d.getAsString();
            if (pathsOf.containsKey(decl)) {
                JsonElement message = element(decl).get("deprecated");
                JsonObject o = new JsonObject();
                o.addProperty("path", shortestPath(decl));
                if (message != null && message.isJsonPrimitive() && message.getAsJsonPrimitive().isString()) {
                    o.addProperty("message", message.getAsString());
                }
                deprecated.add(o);
            }
        }
        deprecated.sort(Comparator.comparing(o -> str(o, "path")));
        JsonObject out = new JsonObject();
        out.addProperty("schema_version", version);
        out.add("versions_with_new_elements", toJson(versions));
        out.add("changes", outVersions);
        out.add("deprecated", toJson(deprecated));
        return out;
    }

    // ----------------------------------------------------------------- coverage

    /** How often an element path occurs in a document, and how often with content. */
    public record Occurrence(int present, int filled) {
    }

    static final int MAX_GAPS = 150;

    /**
     * Which datapoints of the regulatory templates in a document are filled: for each template version whose
     * container occurs (or only {@code template} / {@code templateVersion}), the datapoints that are filled,
     * empty or missing, and which missing ones the schema requires.
     *
     * @param document element path ({@code /FundsXML4/...}) → occurrences, from one pass over the document
     */
    public JsonObject coverage(Map<String, Occurrence> document, String template, String templateVersion) {
        JsonObject out = new JsonObject();
        String tid = template == null || template.isBlank() ? null : templateId(template);
        if (template != null && !template.isBlank() && tid == null) {
            out.addProperty("error", "unknown template " + template);
            out.add("templates", toJson(new TreeSet<>(templates.stream().map(t -> str(t, "template")).toList())));
            return out;
        }
        String wanted = templateVersion == null || templateVersion.isBlank() ? null
                : templateVersion.strip().replaceFirst("^[vV]+", "");
        List<JsonObject> inDocument = new ArrayList<>();
        JsonArray present = new JsonArray();
        for (JsonObject t : templates) {
            if (!document.containsKey(str(t, "container"))) {
                continue;
            }
            present.add(str(t, "template") + " " + str(t, "version"));
            boolean sameTemplate = tid == null || tid.equals(str(t, "template"));
            String v = str(t, "version");
            boolean sameVersion = wanted == null || v.equals(wanted) || v.equals(wanted + ".0");
            if (sameTemplate && sameVersion) {
                inDocument.add(t);
            }
        }
        out.addProperty("schema_version", version);
        if (inDocument.isEmpty()) {
            out.addProperty("error", (tid == null ? "the document contains no regulatory template"
                    : "the document contains no " + tid + (wanted == null ? "" : " " + wanted))
                    + " this schema version knows");
            out.add("templates_in_document", present);
            return out;
        }
        JsonArray results = new JsonArray();
        for (JsonObject t : inDocument) {
            results.add(templateCoverage(document, t));
        }
        out.add("templates", results);
        out.addProperty("message", "filled: the element occurs with content; empty: it occurs without; missing: "
                + "it does not occur. required: the schema requires it wherever its template occurs.");
        return out;
    }

    private JsonObject templateCoverage(Map<String, Occurrence> document, JsonObject t) {
        String tid = str(t, "template");
        String tv = str(t, "version");
        String container = str(t, "container");
        int filled = 0;
        int empty = 0;
        int missing = 0;
        int requiredMissing = 0;
        int ranges = 0;
        int rangesFilled = 0;
        List<String> filledCodes = new ArrayList<>();
        List<JsonObject> gaps = new ArrayList<>();
        for (JsonObject f : fields) {
            if (!tid.equals(str(f, "template")) || !tv.equals(str(f, "version"))) {
                continue;
            }
            Occurrence o = document.get(str(f, "path"));
            if ("range".equals(str(f, "kind"))) {
                ranges++;
                rangesFilled += o != null && o.filled() > 0 ? 1 : 0;
                continue;
            }
            if (o != null && o.filled() > 0) {
                filled++;
                filledCodes.add(str(f, "code"));
                continue;
            }
            boolean required = requiredBelow(container, str(f, "path"));
            String status = o == null ? "missing" : "empty";
            if (o == null) {
                missing++;
                requiredMissing += required ? 1 : 0;
            } else {
                empty++;
            }
            JsonObject g = new JsonObject();
            g.addProperty("code", str(f, "code"));
            putTruthy(g, "label", clip(str(f, "label"), 80));
            g.addProperty("path", str(f, "path"));
            g.addProperty("status", status);
            g.addProperty("required", required);
            gaps.add(g);
        }
        gaps.sort(Comparator.comparing((JsonObject g) -> !g.get("required").getAsBoolean())
                .thenComparing(g -> str(g, "code")));
        JsonObject r = new JsonObject();
        r.addProperty("template", tid);
        r.addProperty("version", tv);
        r.addProperty("container", container);
        r.addProperty("occurrences", document.get(container).present());
        r.addProperty("datapoints", filled + empty + missing);
        r.addProperty("filled", filled);
        r.addProperty("empty", empty);
        r.addProperty("missing", missing);
        r.addProperty("required_missing", requiredMissing);
        if (ranges > 0) {
            r.addProperty("ranges", ranges);
            r.addProperty("ranges_filled", rangesFilled);
        }
        r.add("filled_codes", toJson(filledCodes));
        r.addProperty("gaps_total", gaps.size());
        r.add("gaps", toJson(gaps.subList(0, Math.min(MAX_GAPS, gaps.size()))));
        return r;
    }

    /** Whether every element from below {@code container} down to {@code path} is required (min 1, no choice). */
    private boolean requiredBelow(String container, String path) {
        if (!path.startsWith(container + "/")) {
            return false;
        }
        StringBuilder prefix = new StringBuilder(container);
        for (String step : path.substring(container.length() + 1).split("/")) {
            prefix.append('/').append(step);
            List<String> decls = byPath.get(prefix.toString());
            if (decls == null || decls.isEmpty()) {
                return false;
            }
            JsonObject e = element(decls.get(0));
            if (e.get("min").getAsInt() < 1 || truthy(e, "choice")) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------ core coverage

    static final int MAX_FIELDS = 200;
    static final int MAX_UNUSED = 60;
    private Map<String, List<String>> childPaths;

    /** The schema paths one level below a path (built on first use). */
    private synchronized List<String> childPaths(String path) {
        if (childPaths == null) {
            Map<String, List<String>> m = new HashMap<>();
            for (String p : byPath.keySet()) {
                int i = p.lastIndexOf('/');
                if (i > 0) {
                    m.computeIfAbsent(p.substring(0, i), k -> new ArrayList<>()).add(p);
                }
            }
            childPaths = m;
        }
        return childPaths.getOrDefault(path, List.of());
    }

    private JsonObject decl(String path) {
        List<String> decls = byPath.get(path);
        return decls == null || decls.isEmpty() ? null : element(decls.get(0));
    }

    /** A repeating element with children: one instance per record (fund, share class, position, asset, ...). */
    private boolean isRecord(String path) {
        return repeats(path) && !childPaths(path).isEmpty();
    }

    private boolean repeats(String path) {
        JsonObject e = decl(path);
        if (e == null) {
            return false;
        }
        JsonElement max = e.get("max");
        if (max == null || max.isJsonNull()) {
            return true;
        }
        String m = max.getAsString();
        return m.equals("unbounded") || Integer.parseInt(m) > 1;
    }

    private boolean requiredChild(String path) {
        JsonObject e = decl(path);
        return e != null && e.get("min").getAsInt() >= 1 && !truthy(e, "choice");
    }

    private static boolean inTemplate(String path) {
        return path.startsWith(ROOT + "/RegulatoryReportings");
    }

    /** Leaf paths below {@code record}, not descending into repeating children (their own records). */
    private void fieldsBelow(String record, String path, List<String> leaves, List<String> subRecords) {
        for (String c : childPaths(path)) {
            if (recursive.contains(c)) {
                continue;
            }
            if (isRecord(c)) {
                subRecords.add(c);
                continue;
            }
            List<String> grand = childPaths(c);
            if (grand.isEmpty()) {
                leaves.add(c);
            } else {
                fieldsBelow(record, c, leaves, subRecords);
            }
        }
    }

    /** Required elements that occur less often than their parent: missing in that many instances. */
    private List<JsonObject> requiredGaps(Map<String, Occurrence> document, String record) {
        List<JsonObject> gaps = new ArrayList<>();
        java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>(List.of(record));
        while (!todo.isEmpty()) {
            String parent = todo.pop();
            Occurrence po = document.get(parent);
            if (po == null) {
                continue;
            }
            for (String c : childPaths(parent)) {
                if (recursive.contains(c) || isRecord(c)) {
                    if (isRecord(c) && requiredChild(c) && !document.containsKey(c)) {
                        gaps.add(gap(c, record, po.present(), po.present()));
                    }
                    continue;
                }
                Occurrence co = document.get(c);
                if (requiredChild(c)) {
                    int missing = po.present() - (co == null ? 0 : co.present());
                    if (missing > 0) {
                        gaps.add(gap(c, record, missing, po.present()));
                    }
                }
                if (co != null) {
                    todo.push(c);
                }
            }
        }
        gaps.sort(Comparator.comparing(g -> str(g, "path")));
        return gaps;
    }

    private static JsonObject gap(String path, String record, int missing, int of) {
        JsonObject g = new JsonObject();
        g.addProperty("path", relative(record, path));
        g.addProperty("missing_in", missing);
        g.addProperty("of", of);
        return g;
    }

    private static String relative(String record, String path) {
        return path.equals(record) ? "." : path.startsWith(record + "/") ? path.substring(record.length() + 1) : path;
    }

    /**
     * Completeness of the core data of a document. Without {@code focus}: every kind of record the document
     * contains (funds, share classes, prices, positions, assets, transactions, ...) with its instances, how many
     * of its fields are used and the required elements missing in some instances. With {@code focus} (a path or
     * a unique tail): per field of that record how many instances fill it, the required gaps and the optional
     * fields never used.
     */
    public JsonObject coreCoverage(Map<String, Occurrence> document, String focus) {
        JsonObject out = new JsonObject();
        out.addProperty("schema_version", version);
        if (focus == null || focus.isBlank()) {
            List<String> records = document.keySet().stream()
                    .filter(p -> !inTemplate(p) && (p.equals(ROOT) || isRecord(p)) && byPath.containsKey(p))
                    .sorted().toList();
            JsonArray list = new JsonArray();
            for (String r : records) {
                List<String> leaves = new ArrayList<>();
                fieldsBelow(r, r, leaves, new ArrayList<>());
                long used = leaves.stream().filter(l -> {
                    Occurrence o = document.get(l);
                    return o != null && o.filled() > 0;
                }).count();
                JsonObject e = new JsonObject();
                e.addProperty("path", r);
                e.addProperty("instances", document.get(r).present());
                e.addProperty("fields_used", used);
                e.addProperty("fields_in_schema", leaves.size());
                List<JsonObject> gaps = requiredGaps(document, r);
                e.addProperty("required_gaps", gaps.size());
                list.add(e);
            }
            out.add("records", list);
            JsonArray templatesFound = new JsonArray();
            templates.stream().filter(t -> document.containsKey(str(t, "container")))
                    .forEach(t -> templatesFound.add(str(t, "template") + " " + str(t, "version")));
            out.add("templates_in_document", templatesFound);
            out.addProperty("message", "give path (one of these records, or any element path) for the fields of "
                    + "one record; give template for the datapoints of a regulatory template");
            return out;
        }
        List<String> matches = resolve(focus).stream().filter(document::containsKey).toList();
        if (matches.isEmpty()) {
            out.addProperty("error", "the document has no element at " + focus);
            List<String> known = resolve(focus);
            if (!known.isEmpty()) {
                out.add("schema_paths", toJson(known.subList(0, Math.min(10, known.size()))));
            }
            return out;
        }
        JsonArray results = new JsonArray();
        for (String record : matches.subList(0, Math.min(5, matches.size()))) {
            results.add(recordCoverage(document, record));
        }
        out.add("records", results);
        if (matches.size() > 5) {
            out.addProperty("note", matches.size() + " places match; give a longer path for the others");
        }
        out.addProperty("message", "filled: instances in which the field has content; required: the schema "
                + "requires it wherever its parent occurs");
        return out;
    }

    private JsonObject recordCoverage(Map<String, Occurrence> document, String record) {
        List<String> leaves = new ArrayList<>();
        List<String> subRecords = new ArrayList<>();
        fieldsBelow(record, record, leaves, subRecords);
        int instances = document.get(record).present();
        List<JsonObject> used = new ArrayList<>();
        List<String> unused = new ArrayList<>();
        for (String leaf : leaves) {
            Occurrence o = document.get(leaf);
            if (o == null || o.filled() == 0) {
                if (!requiredBelow(record, leaf)) {
                    unused.add(relative(record, leaf));
                }
                continue;
            }
            JsonObject f = new JsonObject();
            f.addProperty("path", relative(record, leaf));
            f.addProperty("filled", o.filled());
            if (o.present() > o.filled()) {
                f.addProperty("empty", o.present() - o.filled());
            }
            f.addProperty("required", requiredBelow(record, leaf));
            used.add(f);
        }
        used.sort(Comparator.comparingInt((JsonObject f) -> -f.get("filled").getAsInt())
                .thenComparing(f -> str(f, "path")));
        JsonObject r = new JsonObject();
        r.addProperty("path", record);
        r.addProperty("instances", instances);
        r.addProperty("fields_in_schema", leaves.size());
        r.addProperty("fields_used", used.size());
        r.add("fields", toJson(used.subList(0, Math.min(MAX_FIELDS, used.size()))));
        r.add("required_gaps", toJson(requiredGaps(document, record)));
        r.addProperty("unused_optional_total", unused.size());
        r.add("unused_optional", toJson(unused.subList(0, Math.min(MAX_UNUSED, unused.size()))));
        JsonArray subs = new JsonArray();
        for (String sub : subRecords) {
            Occurrence o = document.get(sub);
            if (o != null) {
                JsonObject s2 = new JsonObject();
                s2.addProperty("path", relative(record, sub));
                s2.addProperty("instances", o.present());
                subs.add(s2);
            }
        }
        r.add("repeating_children", subs);
        return r;
    }

    // ----------------------------------------------------------------- skeleton

    private static final Map<String, String> KNOWN_VALUES = Map.of("ISOCurrencyCodeType", "EUR",
            "ISOCountryCodeType", "AT", "ISOLanguageCodeType", "en");
    private static final Map<String, String> BUILTIN_VALUES = Map.ofEntries(
            Map.entry("xs:date", "2025-12-31"), Map.entry("xs:dateTime", "2025-12-31T00:00:00"),
            Map.entry("xs:time", "00:00:00"), Map.entry("xs:gYear", "2025"), Map.entry("xs:gYearMonth", "2025-12"),
            Map.entry("xs:boolean", "true"), Map.entry("xs:anyURI", "https://example.com"),
            Map.entry("xs:language", "en"), Map.entry("xs:duration", "P1D"), Map.entry("xs:base64Binary", "AA=="),
            Map.entry("xs:hexBinary", "00"));
    private static final Set<String> INTEGER_TYPES = Set.of("xs:integer", "xs:int", "xs:long", "xs:short",
            "xs:byte", "xs:nonNegativeInteger", "xs:positiveInteger", "xs:unsignedInt", "xs:unsignedLong",
            "xs:unsignedShort", "xs:unsignedByte");
    private static final Set<String> DECIMAL_TYPES = Set.of("xs:decimal", "xs:double", "xs:float");

    private static final class SkeletonState {
        int ids;
        final List<JsonObject> values = new ArrayList<>();
        final List<String> notes = new ArrayList<>();

        void value(String path, String value, String reason) {
            JsonObject v = new JsonObject();
            v.addProperty("path", path);
            v.addProperty("value", value);
            v.addProperty("reason", reason);
            values.add(v);
        }
    }

    /**
     * A minimal document: the required elements, plus the elements on the way to each {@code include} path and
     * their required children. Values are placeholders that fit the types; the result is a draft to validate.
     */
    public JsonObject skeleton(List<String> include) {
        List<String> targets = new ArrayList<>();
        JsonArray problems = new JsonArray();
        for (String p : include == null ? List.<String>of() : include) {
            List<String> m = resolve(p);
            JsonObject problem = new JsonObject();
            problem.addProperty("path", p);
            if (m.isEmpty()) {
                problem.addProperty("error", "not found");
                problems.add(problem);
            } else if (m.size() > 1 && m.stream().map(byPath::get).distinct().count() > 1) {
                problem.addProperty("error", "ambiguous");
                problem.add("candidates", toJson(m.subList(0, Math.min(10, m.size()))));
                problems.add(problem);
            } else {
                targets.add(m.size() == 1 ? m.get(0) : shortestPath(byPath.get(m.get(0)).get(0)));
            }
        }
        JsonObject out = new JsonObject();
        if (!problems.isEmpty()) {
            out.addProperty("error", "some include paths cannot be used");
            out.add("problems", problems);
            return out;
        }
        SkeletonState state = new SkeletonState();
        List<String> lines = new ArrayList<>();
        emit(ROOT, "FundsXML4", targets, 0, lines, state);
        boolean referencesAssets = state.values.stream().anyMatch(v -> str(v, "reason").contains("IDREF"));
        if (referencesAssets && targets.stream().noneMatch(t -> t.startsWith(ROOT + "/AssetMasterData"))) {
            state.notes.add("the document references assets (IDREF); include /FundsXML4/AssetMasterData/Asset so "
                    + "that the references resolve");
        }
        out.addProperty("schema_version", version);
        out.add("include", toJson(targets));
        out.addProperty("xml", String.join("\n", lines) + "\n");
        out.addProperty("values_total", state.values.size());
        out.add("values", toJson(state.values.subList(0, Math.min(200, state.values.size()))));
        out.add("notes", toJson(state.notes));
        out.addProperty("message", "every value is a placeholder of the right type: replace them, then validate");
        return out;
    }

    private static boolean onTarget(List<String> targets, String path) {
        return targets.stream().anyMatch(x -> x.equals(path) || x.startsWith(path + "/"));
    }

    private void emit(String path, String decl, List<String> targets, int depth, List<String> lines,
                      SkeletonState state) {
        JsonObject e = element(decl);
        String etype = Objects.requireNonNullElse(str(e, "type"), "");
        JsonObject t = Objects.requireNonNullElse(type(etype), new JsonObject());
        String indent = "  ".repeat(depth);
        StringBuilder attrs = new StringBuilder();
        for (JsonElement ae : arr(t, "attributes")) {
            JsonObject a = ae.getAsJsonObject();
            if ("required".equals(str(a, "use"))) {
                String v = value(str(a, "type"), path + "/@" + str(a, "name"), state);
                attrs.append(' ').append(str(a, "name")).append("=\"").append(xmlEscape(v, true)).append('"');
            }
        }
        String name = str(e, "name");
        boolean simple = etype.startsWith("xs:") || "simple".equals(str(t, "kind"));
        if (simple || truthy(t, "text")) {
            String v;
            if (name.equals("SingleFundFlag")) {
                String parent = path.substring(0, path.lastIndexOf('/'));
                v = targets.stream().anyMatch(x -> x.startsWith(parent + "/Subfunds")) ? "false" : "true";
                state.value(path, v, "follows the SingleFund/Subfunds choice");
            } else {
                v = value(simple ? etype : str(t, "text"), path, state);
            }
            lines.add(indent + "<" + name + attrs + ">" + xmlEscape(v, false) + "</" + name + ">");
            return;
        }
        List<String[]> children = new ArrayList<>();
        Map<List<String>, String> decided = new HashMap<>();
        for (JsonElement ce0 : arr(t, "children")) {
            String c = ce0.getAsString();
            JsonObject ce = element(c);
            String cname = str(ce, "name");
            String cpath = path + "/" + cname;
            if (!byPath.containsKey(cpath)) {
                continue;
            }
            int min = ce.get("min").getAsInt();
            if (truthy(ce, "choice")) {
                List<String> group = new ArrayList<>();
                arr(ce, "choice").forEach(g -> group.add(g.getAsString()));
                if (!decided.containsKey(group)) {
                    String picked = group.stream().filter(n -> onTarget(targets, path + "/" + n)).findFirst()
                            .orElse(null);
                    if (picked == null && min >= 1) {
                        picked = group.get(0);
                    }
                    decided.put(group, picked);
                }
                if (!cname.equals(decided.get(group))) {
                    continue;
                }
            } else if (!(min >= 1 || onTarget(targets, cpath))) {
                continue;
            }
            if (recursive.contains(cpath) || depth > 40) {
                state.notes.add(cpath + " repeats an ancestor and was left out");
                continue;
            }
            children.add(new String[] {cpath, c});
        }
        if (children.isEmpty()) {
            lines.add(indent + "<" + name + attrs + "/>");
            return;
        }
        lines.add(indent + "<" + name + attrs + ">");
        for (String[] child : children) {
            emit(child[0], child[1], targets, depth + 1, lines, state);
        }
        lines.add(indent + "</" + name + ">");
    }

    private record Resolved(String base, JsonObject facets, JsonArray enumeration) {
    }

    /** Built-in base, merged facets (the derived type wins) and enumeration of a simple type. */
    private Resolved resolved(String typeName) {
        JsonObject facets = new JsonObject();
        JsonArray enumeration = new JsonArray();
        String name = typeName;
        int seen = 0;
        while (name != null && !name.isEmpty() && !name.startsWith("xs:") && seen < 20) {
            JsonObject t = Objects.requireNonNullElse(type(name), new JsonObject());
            JsonObject f = obj(t, "facets");
            if (f != null) {
                for (Map.Entry<String, JsonElement> x : f.entrySet()) {
                    if (!facets.has(x.getKey())) {
                        facets.add(x.getKey(), x.getValue());
                    }
                }
            }
            if (enumeration.isEmpty() && truthy(t, "enumeration")) {
                enumeration = t.getAsJsonArray("enumeration");
            }
            if (truthy(t, "union")) {
                name = t.getAsJsonArray("union").get(0).getAsString();
            } else {
                String base = str(t, "base");
                name = base != null && !base.isEmpty() ? base : str(t, "builtin_base");
            }
            seen++;
        }
        return new Resolved(name == null || name.isEmpty() ? "xs:string" : name, facets, enumeration);
    }

    private String value(String typeName, String path, SkeletonState state) {
        String typ = typeName == null ? "xs:string" : typeName;
        String v;
        String reason;
        if (KNOWN_VALUES.containsKey(typ)) {
            v = KNOWN_VALUES.get(typ);
            reason = "example code";
        } else {
            Resolved r = resolved(typ);
            String base = r.base();
            JsonArray patterns = arr(r.facets(), "pattern");
            String sample = patterns.isEmpty() ? null : sampleFromPattern(patterns.get(0).getAsString());
            if (!r.enumeration().isEmpty()) {
                v = str(r.enumeration().get(0).getAsJsonObject(), "value");
                reason = "first of " + r.enumeration().size() + " codes";
            } else if (base.equals("xs:ID")) {
                state.ids++;
                v = "ID_" + state.ids;
                reason = "xs:ID, unique in the document";
            } else if (base.equals("xs:IDREF") || base.equals("xs:IDREFS")) {
                v = "ID_1";
                reason = "IDREF to an xs:ID such as /FundsXML4/AssetMasterData/Asset/UniqueID";
            } else if (sample != null) {
                v = sample;
                reason = "matches the pattern";
            } else if (BUILTIN_VALUES.containsKey(base)) {
                v = BUILTIN_VALUES.get(base);
                reason = base;
            } else if (INTEGER_TYPES.contains(base) || DECIMAL_TYPES.contains(base)) {
                v = number(base, r.facets());
                reason = base;
            } else {
                v = "TODO";
                reason = "text";
                Integer n = facetInt(r.facets(), "length", "minLength");
                if (n != null && n > v.length()) {
                    v = v + "X".repeat(n - v.length());
                }
                Integer m = facetInt(r.facets(), "length", "maxLength");
                if (m != null && m < v.length()) {
                    v = v.substring(0, m);
                }
            }
        }
        state.value(path, v, reason);
        return v;
    }

    /** The first of the facets that is present and not 0 (as Python's {@code a or b}). */
    private static Integer facetInt(JsonObject facets, String first, String second) {
        for (String k : List.of(first, second)) {
            JsonElement e = facets.get(k);
            if (e != null && !e.isJsonNull()) {
                int n = new java.math.BigDecimal(e.getAsString()).intValue();
                if (n != 0) {
                    return n;
                }
            }
        }
        return null;
    }

    private static String number(String base, JsonObject facets) {
        try {
            if (facets.has("minInclusive")) {
                return new java.math.BigDecimal(facets.get("minInclusive").getAsString()).toPlainString();
            }
            if (facets.has("minExclusive")) {
                return new java.math.BigDecimal(facets.get("minExclusive").getAsString())
                        .add(java.math.BigDecimal.ONE).toPlainString();
            }
        } catch (NumberFormatException e) {
            // fall through to the default
        }
        return base.equals("xs:positiveInteger") ? "1" : "0";
    }

    private static String xmlEscape(String text, boolean attribute) {
        String t = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return attribute ? t.replace("\"", "&quot;") : t;
    }

    /** A short string matching a simple XSD pattern (first alternative, minimum repetitions), or null. */
    static String sampleFromPattern(String pattern) {
        try {
            PatternSampler s = new PatternSampler(pattern);
            String sample = s.alternation();
            if (s.pos != pattern.length()) {
                return null;
            }
            return Pattern.compile(pattern).matcher(sample).matches() ? sample : null;
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            return null;
        }
    }

    private static final class PatternSampler {
        private final String p;
        int pos;

        PatternSampler(String pattern) {
            this.p = pattern;
        }

        String alternation() {
            String first = sequence();
            while (pos < p.length() && p.charAt(pos) == '|') {
                pos++;
                sequence(); // parsed and dropped: the first alternative is used
            }
            return first;
        }

        String sequence() {
            StringBuilder out = new StringBuilder();
            while (pos < p.length() && p.charAt(pos) != '|' && p.charAt(pos) != ')') {
                String a = atom();
                out.append(a.repeat(quantifier()));
            }
            return out.toString();
        }

        private static String escape(char c) {
            return switch (c) {
                case 'd' -> "0";
                case 'w' -> "a";
                case 's' -> " ";
                default -> String.valueOf(c);
            };
        }

        String atom() {
            char ch = p.charAt(pos);
            if (ch == '(') {
                pos++;
                String inner = alternation();
                if (pos >= p.length() || p.charAt(pos) != ')') {
                    throw new IllegalArgumentException("unbalanced group");
                }
                pos++;
                return inner;
            }
            if (ch == '[') {
                int end = pos + 1;
                if (end < p.length() && p.charAt(end) == '^') {
                    throw new IllegalArgumentException("negated class");
                }
                String first = null;
                while (end < p.length() && p.charAt(end) != ']') {
                    String c;
                    if (p.charAt(end) == '\\') {
                        c = escape(p.charAt(end + 1));
                        end += 2;
                    } else {
                        c = String.valueOf(p.charAt(end));
                        end++;
                    }
                    first = first == null ? c : first;
                }
                if (end >= p.length() || first == null) {
                    throw new IllegalArgumentException("bad class");
                }
                pos = end + 1;
                return first;
            }
            if (ch == '\\') {
                char c = p.charAt(pos + 1);
                pos += 2;
                return escape(c);
            }
            if ("{}?*+".indexOf(ch) >= 0) {
                throw new IllegalArgumentException("misplaced quantifier");
            }
            pos++;
            return ch == '.' ? "X" : String.valueOf(ch);
        }

        int quantifier() {
            if (pos >= p.length()) {
                return 1;
            }
            char ch = p.charAt(pos);
            if (ch == '?' || ch == '*') {
                pos++;
                return 0;
            }
            if (ch == '+') {
                pos++;
                return 1;
            }
            if (ch == '{') {
                int end = p.indexOf('}', pos);
                if (end < 0) {
                    throw new IllegalArgumentException("unclosed quantifier");
                }
                int n = Integer.parseInt(p.substring(pos + 1, end).split(",", -1)[0]);
                pos = end + 1;
                return n;
            }
            return 1;
        }
    }
}
