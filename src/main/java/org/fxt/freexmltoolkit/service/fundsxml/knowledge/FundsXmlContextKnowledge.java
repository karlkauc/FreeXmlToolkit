package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.service.ai.context.DomainKnowledge;
import org.fxt.freexmltoolkit.service.fundsxml.FundsXmlDataQuality;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * The installed FundsXML knowledge pack for the requests of the in-app assistant: the same search and descriptions the
 * MCP tools offer ({@link FundsXmlKnowledgeTools}), as short text.
 */
public final class FundsXmlContextKnowledge implements DomainKnowledge {

    private static final Logger LOGGER = LogManager.getLogger(FundsXmlContextKnowledge.class);
    private static final int MAX_CODES = 40;
    private static final int MAX_DATAPOINTS = 10;

    private static final int MAX_WORDS = 8;
    /** Endings of German and English inflection, as {@link FundsXmlKnowledge#words} writes them. */
    private static final List<String> ENDINGS = List.of("en", "es", "er", "em", "e", "n", "s");
    /** Words of a question that say how to answer it, not what it is about. */
    private static final Set<String> FILLERS = Set.of("aller", "alle", "alles", "alphabetisch", "auf", "aufsteigend",
            "absteigend", "aus", "bei", "das", "dem", "den", "der", "des", "die", "ein", "eine", "einem", "einen", "einer",
            "einmal", "erste", "ersten", "fuer", "gerundet", "gib", "groesste", "groessten", "hat", "heisst", "hoch",
            "hoechste", "hoechsten", "ist", "jede", "jeden", "jeder", "jedes", "kleinste", "mit", "nach", "nenne", "nicht",
            "nur", "sind", "sortiert", "und", "viele", "von", "wann", "was", "welche", "welchem", "welchen", "welcher",
            "welches", "werden", "wie", "wird", "zeige", "zeile", "zuerst", "zum", "zur", "zwei", "drei",
            "all", "alphabetically", "and", "are", "ascending", "count", "decimals", "descending", "each", "every",
            "first", "for", "from", "give", "has", "have", "highest", "how", "largest", "list", "lowest", "many", "most",
            "often", "once", "one", "only", "per", "rounded", "show", "sorted", "that", "the", "three", "two", "what",
            "when", "which", "who", "with");

    private final FundsXmlKnowledge knowledge;

    public FundsXmlContextKnowledge(FundsXmlKnowledge knowledge) {
        this.knowledge = knowledge;
    }

    /**
     * Knowledge for FundsXML documents while the extension is on and a pack is installed. The version is that of the
     * application's active schema, never the one the document names: that would be a value of the document.
     */
    public static Source source(FundsXmlKnowledgeStore store, Supplier<String> activeSchemaVersion,
                                BooleanSupplier enabled) {
        return xml -> {
            if (!enabled.getAsBoolean() || xml == null || !FundsXmlDataQuality.isFundsXml(xml)) {
                return Optional.empty();
            }
            Optional<String> version = store.defaultVersion(activeSchemaVersion.get());
            if (version.isEmpty()) {
                return Optional.empty();
            }
            try {
                return Optional.of(new FundsXmlContextKnowledge(store.load(version.get())));
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("The FundsXML knowledge pack {} cannot be read", version.get(), e);
                return Optional.empty();
            }
        };
    }

    @Override
    public String name() {
        return "FundsXML " + knowledge.version();
    }

    /**
     * The search is made for a few key words. A question is a sentence, so it is reduced to the words the pack knows, and
     * besides all of them together every word is looked up alone: one that is rare in the documentation ("the names of
     * …") must not hide the others. The results take turns.
     */
    @Override
    public List<Hit> find(String question, Locale language, int limit) {
        List<String> words = keyWords(question);
        List<JsonArray> searches = new ArrayList<>();
        if (words.size() != 1) {
            searches.add(search(String.join(" ", words), language, limit));
        }
        words.forEach(word -> searches.add(search(word, language, limit)));
        Map<String, Hit> hits = new LinkedHashMap<>();
        for (int rank = 0; rank < limit && hits.size() < limit; rank++) {
            for (JsonArray results : searches) {
                if (rank < results.size() && hits.size() < limit) {
                    JsonObject result = results.get(rank).getAsJsonObject();
                    hits.computeIfAbsent(result.get("path").getAsString(), path -> hit(path, result));
                }
            }
        }
        return List.copyOf(hits.values());
    }

    private JsonArray search(String words, Locale language, int limit) {
        return words.isBlank() ? new JsonArray()
                : knowledge.findElement(words, lang(language), null, limit).getAsJsonArray("results");
    }

    private Hit hit(String path, JsonObject result) {
        Set<String> paths = new LinkedHashSet<>();
        paths.add(path);
        paths.addAll(knowledge.placesOf(path));
        for (JsonElement other : array(result, "same_field_elsewhere")) {
            paths.addAll(knowledge.placesOf(other.getAsString()));
        }
        return new Hit(List.copyOf(paths), knowledge.childNames(path), summary(result));
    }

    /** The words of a question the pack knows, a German or English ending removed where only the stem is known. */
    List<String> keyWords(String question) {
        Set<String> known = new LinkedHashSet<>();
        for (String word : FundsXmlKnowledge.words(question)) {
            if (word.length() < 3 || FILLERS.contains(word)) {
                continue;
            }
            if (knowledge.knows(word)) {
                known.add(word);
                continue;
            }
            for (String ending : ENDINGS) {
                String stem = word.endsWith(ending) ? word.substring(0, word.length() - ending.length()) : "";
                if (stem.length() >= 4 && knowledge.knows(stem)) {
                    known.add(stem);
                    break;
                }
            }
        }
        return known.stream().limit(MAX_WORDS).toList();
    }

    @Override
    public Optional<String> describe(String path, Locale language) {
        JsonObject d = knowledge.describe(path, null, lang(language));
        if (!d.has("found") || !d.get("found").getAsBoolean() || d.has("requested_path")) {
            return Optional.empty(); // unknown, or only something similar
        }
        JsonObject element = d.has("declarations") ? d.getAsJsonArray("declarations").get(0).getAsJsonObject() : d;
        StringBuilder text = new StringBuilder(d.get("path").getAsString()).append(": ").append(summary(element));
        JsonArray codes = array(element, "enumeration");
        if (!codes.isEmpty()) {
            text.append("\nallowed values: ");
            for (int i = 0; i < Math.min(MAX_CODES, codes.size()); i++) {
                JsonObject code = codes.get(i).getAsJsonObject();
                text.append(i == 0 ? "" : "; ").append(code.get("value").getAsString());
                if (code.has("doc") && !code.get("doc").isJsonNull()) {
                    text.append(" = ").append(code.get("doc").getAsString());
                }
            }
            if (codes.size() > MAX_CODES) {
                text.append("; … ").append(codes.size()).append(" in total");
            }
        }
        JsonArray points = array(element, "datapoints");
        if (!points.isEmpty()) {
            Set<String> names = new LinkedHashSet<>();
            for (JsonElement p : points) {
                JsonObject point = p.getAsJsonObject();
                names.add((text(point, "template") + " " + text(point, "code") + " " + text(point, "label")).strip());
            }
            text.append("\nregulatory data points: ").append(String.join("; ", names.stream().limit(MAX_DATAPOINTS)
                    .toList()));
        }
        return Optional.of(text.toString());
    }

    private static String summary(JsonObject element) {
        String type = text(element, "builtin_base").isEmpty() ? text(element, "type") : text(element, "builtin_base");
        String doc = text(element, "doc").replaceAll("\\s+", " ");
        return (type.isEmpty() ? "" : "(" + type + ") ") + doc;
    }

    private static String lang(Locale language) {
        String code = language == null ? "en" : language.getLanguage();
        return List.of("de", "fr").contains(code) ? code : "en";
    }

    private static String text(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value == null || !value.isJsonPrimitive() ? "" : value.getAsString().strip();
    }

    private static JsonArray array(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value == null || !value.isJsonArray() ? new JsonArray() : value.getAsJsonArray();
    }
}
