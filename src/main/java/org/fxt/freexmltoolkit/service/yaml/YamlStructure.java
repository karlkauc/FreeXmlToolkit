package org.fxt.freexmltoolkit.service.yaml;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.common.ScalarStyle;
import org.snakeyaml.engine.v2.comments.CommentLine;
import org.snakeyaml.engine.v2.composer.Composer;
import org.snakeyaml.engine.v2.exceptions.Mark;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.nodes.Tag;
import org.snakeyaml.engine.v2.parser.ParserImpl;
import org.snakeyaml.engine.v2.scanner.StreamReader;

/**
 * What YAML says about its values beyond their data: anchors and the aliases that use them, merge
 * keys ({@code <<}) with the keys a mapping inherits or overrides, the style a scalar is written in
 * (plain, quoted, literal, folded, with its chomping), explicit tags, the comments of a key, and how
 * a plain scalar is read (string, integer, float, boolean, null). Paths are those of
 * {@link YamlDocument} (with the document's index first when the file has several documents).
 * Lenient: a text that does not parse gives an empty structure.
 */
public final class YamlStructure {

    /**
     * A value of the document.
     *
     * @param keyStart     offset of its key, or -1
     * @param valueStart   offset of the value as written (for an alias: of {@code *name})
     * @param valueEnd     end of the value as written
     * @param anchor       its anchor ({@code &name}), or {@code null}
     * @param aliasOf      the anchor an alias here refers to, or {@code null}
     * @param tag          an explicit tag ({@code !Ref}, {@code !!str}), or {@code null}
     * @param style        the style of a scalar ({@code plain}, {@code single}, {@code double}, {@code literal},
     *                     {@code folded}), {@code null} for a collection
     * @param chomping     for a block scalar: {@code clip}, {@code strip} ({@code -}) or {@code keep} ({@code +})
     * @param readAs       for a scalar: {@code string}, {@code integer}, {@code float}, {@code boolean}, {@code null}
     * @param scalar       the scalar's text value, or {@code null}
     * @param comment      the comments above the key and after the value, or {@code null}
     * @param merges       the anchors a mapping merges with {@code <<}
     * @param inherited    keys the mapping gets from a merge: key → anchor
     * @param overridden   keys the mapping writes itself although a merge has them: key → anchor
     */
    public record Info(List<Object> path, int keyStart, int valueStart, int valueEnd, int line, String anchor,
                       String aliasOf, String tag, String style, String chomping, String readAs, String scalar,
                       String comment, List<String> merges, Map<String, String> inherited,
                       Map<String, String> overridden) {
    }

    /** An alias occurrence: where {@code *name} is written. */
    public record Alias(String anchor, List<Object> path, int line) {
    }

    private static final org.snakeyaml.engine.v2.schema.CoreSchema CORE = new org.snakeyaml.engine.v2.schema.CoreSchema();

    private final String text;
    private final int[] codePointToChar;
    private final int[] lineStarts;
    private final Map<List<Object>, Info> infos = new LinkedHashMap<>();
    private final Map<String, Info> anchors = new LinkedHashMap<>();
    private final List<Alias> aliases = new ArrayList<>();
    private final List<List<String>> documentKeys = new ArrayList<>();
    private int documents;

    private YamlStructure(String text) {
        this.text = text;
        int[] map = null;
        if (text.codePointCount(0, text.length()) != text.length()) {
            map = new int[text.codePointCount(0, text.length()) + 1];
            int cp = 0;
            for (int i = 0; i < text.length(); i = text.offsetByCodePoints(i, 1)) {
                map[cp++] = i;
            }
            map[cp] = text.length();
        }
        codePointToChar = map;
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts.add(i + 1);
            }
        }
        lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
    }

    /** @return the structure of a YAML text (empty when it does not parse) */
    public static YamlStructure of(String text) {
        YamlStructure structure = new YamlStructure(text == null ? "" : text);
        try {
            structure.read();
        } catch (RuntimeException e) {
            structure.infos.clear(); // not valid YAML: the syntax check says why
        }
        return structure;
    }

    private void read() {
        // the default schema and duplicate keys allowed here: the core schema's composer flattens merge
        // keys (<<) away; how a plain scalar is read is resolved with the core schema below, the syntax
        // check reports duplicates
        LoadSettings settings = LoadSettings.builder().setAllowDuplicateKeys(true)
                .setAllowRecursiveKeys(false).setMaxAliasesForCollections(50).setCodePointLimit(Integer.MAX_VALUE)
                .setParseComments(true).build();
        Composer composer = new Composer(settings, new ParserImpl(settings, new StreamReader(settings, text)));
        List<Node> roots = new ArrayList<>();
        while (composer.hasNext()) {
            roots.add(composer.next());
        }
        documents = roots.size();
        boolean several = roots.size() > 1;
        IdentityHashMap<Node, Boolean> visited = new IdentityHashMap<>();
        for (int i = 0; i < roots.size(); i++) {
            Node root = roots.get(i);
            List<String> keys = new ArrayList<>();
            if (root instanceof MappingNode mapping) {
                for (NodeTuple tuple : mapping.getValue()) {
                    if (tuple.getKeyNode() instanceof ScalarNode key && !"<<".equals(key.getValue())) {
                        keys.add(key.getValue());
                    }
                }
            }
            documentKeys.add(keys);
            visit(root, several ? List.of(i) : List.of(), null, visited);
        }
    }

    private int offset(Optional<Mark> mark) {
        if (mark.isEmpty()) {
            return -1;
        }
        int index = mark.get().getIndex();
        if (codePointToChar == null) {
            return Math.min(index, text.length());
        }
        return codePointToChar[Math.min(index, codePointToChar.length - 1)];
    }

    /** @return the 1-based line of an offset */
    public int lineOf(int offset) {
        int i = java.util.Arrays.binarySearch(lineStarts, Math.max(0, offset));
        return i >= 0 ? i + 1 : -i - 1;
    }

    private void visit(Node node, List<Object> path, Node key, IdentityHashMap<Node, Boolean> visited) {
        int keyStart = key == null ? -1 : offset(key.getStartMark());
        boolean alias = visited.put(node, Boolean.TRUE) != null;
        String anchorName = node.getAnchor().map(a -> a.getValue()).orElse(null);
        int valueStart = offset(node.getStartMark());
        int valueEnd = offset(node.getEndMark());
        String aliasOf = null;
        if (alias && anchorName != null) {
            aliasOf = anchorName;
            int from = key != null ? offset(key.getEndMark()) : Math.max(0, keyStart);
            int star = text.indexOf("*" + anchorName, Math.max(0, from));
            valueStart = star;
            valueEnd = star < 0 ? -1 : star + anchorName.length() + 1;
            anchorName = null;
        }
        String tag = null;
        if (!alias && valueStart >= 0 && valueStart < text.length()) {
            int i = valueStart;
            if (text.charAt(i) == '&') {
                while (i < text.length() && !Character.isWhitespace(text.charAt(i))) {
                    i++;
                }
                while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
                    i++;
                }
            }
            if (i < text.length() && text.charAt(i) == '!') {
                int end = i;
                while (end < text.length() && !Character.isWhitespace(text.charAt(end))) {
                    end++;
                }
                tag = text.substring(i, end);
            }
        }
        String style = null;
        String chomping = null;
        String readAs = null;
        String scalarValue = null;
        if (node instanceof ScalarNode scalar && !alias) {
            scalarValue = scalar.getValue();
            ScalarStyle s = scalar.getScalarStyle();
            style = switch (s) {
                case SINGLE_QUOTED -> "single";
                case DOUBLE_QUOTED -> "double";
                case LITERAL -> "literal";
                case FOLDED -> "folded";
                default -> "plain";
            };
            if (s == ScalarStyle.LITERAL || s == ScalarStyle.FOLDED) {
                int indicator = text.indexOf(s == ScalarStyle.LITERAL ? '|' : '>', Math.max(0, valueStart));
                chomping = "clip";
                for (int i = indicator + 1; indicator >= 0 && i < text.length() && i < indicator + 3; i++) {
                    if (text.charAt(i) == '-') {
                        chomping = "strip";
                    } else if (text.charAt(i) == '+') {
                        chomping = "keep";
                    }
                }
            }
            Tag t = s == ScalarStyle.PLAIN ? CORE.getScalarResolver().resolve(scalar.getValue(), true) : Tag.STR;
            if (tag != null) {
                t = Tag.STR; // an explicit tag decides
            }
            readAs = Tag.INT.equals(t) ? "integer" : Tag.FLOAT.equals(t) ? "float" : Tag.BOOL.equals(t) ? "boolean"
                    : Tag.NULL.equals(t) ? "null" : "string";
        }
        String comment = comments(key, node);
        List<String> merges = new ArrayList<>();
        Map<String, String> inherited = new LinkedHashMap<>();
        Map<String, String> overridden = new LinkedHashMap<>();
        if (node instanceof MappingNode mapping && !alias) {
            List<String> own = new ArrayList<>();
            List<Node> sources = new ArrayList<>();
            for (NodeTuple tuple : mapping.getValue()) {
                if (tuple.getKeyNode() instanceof ScalarNode k && "<<".equals(k.getValue()) && k.getScalarStyle() == ScalarStyle.PLAIN) {
                    Node value = tuple.getValueNode();
                    if (value instanceof SequenceNode list) {
                        sources.addAll(list.getValue());
                    } else {
                        sources.add(value);
                    }
                } else if (tuple.getKeyNode() instanceof ScalarNode k) {
                    own.add(k.getValue());
                }
            }
            for (Node source : sources) {
                String name = source.getAnchor().map(a -> a.getValue()).orElse("…");
                merges.add(name);
                if (source instanceof MappingNode merged) {
                    for (NodeTuple tuple : merged.getValue()) {
                        if (tuple.getKeyNode() instanceof ScalarNode k) {
                            if (own.contains(k.getValue())) {
                                overridden.putIfAbsent(k.getValue(), name);
                            } else {
                                inherited.putIfAbsent(k.getValue(), name);
                            }
                        }
                    }
                }
            }
        }
        int line = lineOf(keyStart >= 0 ? keyStart : Math.max(0, valueStart));
        Info info = new Info(List.copyOf(path), keyStart, valueStart, valueEnd, line, anchorName, aliasOf, tag, style,
                chomping, readAs, scalarValue, comment, List.copyOf(merges), Map.copyOf(inherited), Map.copyOf(overridden));
        infos.putIfAbsent(List.copyOf(path), info);
        if (anchorName != null) {
            anchors.putIfAbsent(anchorName, info);
        }
        if (aliasOf != null) {
            aliases.add(new Alias(aliasOf, List.copyOf(path), valueStart < 0 ? line : lineOf(valueStart)));
            return; // the alias' content is the anchor's
        }
        if (node instanceof MappingNode mapping) {
            for (NodeTuple tuple : mapping.getValue()) {
                if (tuple.getKeyNode() instanceof ScalarNode k) {
                    if ("<<".equals(k.getValue()) && k.getScalarStyle() == ScalarStyle.PLAIN) {
                        recordMergeAliases(tuple.getValueNode(), path, visited);
                        continue;
                    }
                    List<Object> child = new ArrayList<>(path);
                    child.add(k.getValue());
                    visit(tuple.getValueNode(), child, k, visited);
                }
            }
        } else if (node instanceof SequenceNode sequence) {
            List<Node> items = sequence.getValue();
            for (int i = 0; i < items.size(); i++) {
                List<Object> child = new ArrayList<>(path);
                child.add(i);
                visit(items.get(i), child, null, visited);
            }
        }
    }

    /** The {@code *name} of a merge key are aliases too (used by …). */
    private void recordMergeAliases(Node value, List<Object> path, IdentityHashMap<Node, Boolean> visited) {
        List<Node> sources = value instanceof SequenceNode list ? list.getValue() : List.of(value);
        for (Node source : sources) {
            source.getAnchor().ifPresent(anchor -> {
                int star = text.indexOf("*" + anchor.getValue());
                aliases.add(new Alias(anchor.getValue(), List.copyOf(path), star < 0 ? 0 : lineOf(star)));
            });
            visited.put(source, Boolean.TRUE);
        }
    }

    private static String comments(Node key, Node value) {
        List<String> lines = new ArrayList<>();
        if (key != null) {
            add(lines, key.getBlockComments());
            add(lines, key.getInLineComments());
        } else {
            add(lines, value.getBlockComments());
        }
        if (value instanceof ScalarNode) {
            add(lines, value.getInLineComments());
        }
        return lines.isEmpty() ? null : String.join("\n", lines);
    }

    private static void add(List<String> lines, List<CommentLine> comments) {
        if (comments == null) {
            return;
        }
        for (CommentLine c : comments) {
            String value = c.getValue();
            if (value != null && !value.isBlank()) {
                lines.add(value.strip());
            }
        }
    }

    // ----- results ------------------------------------------------------------------------------

    /** @return the value at a path, or {@code null} */
    public Info info(List<Object> path) {
        return infos.get(path);
    }

    /** @return all values in document order */
    public List<Info> infos() {
        return List.copyOf(infos.values());
    }

    /** @return the anchors: name → the anchored value */
    public Map<String, Info> anchors() {
        return Map.copyOf(anchors);
    }

    /** @return the anchors in document order */
    public List<Info> anchorList() {
        return List.copyOf(anchors.values());
    }

    /** @return where an anchor is used */
    public List<Alias> aliasesOf(String anchor) {
        return aliases.stream().filter(a -> a.anchor().equals(anchor)).toList();
    }

    /** @return the number of documents */
    public int documents() {
        return documents;
    }

    /** @return the top-level keys of each document */
    public List<List<String>> documentKeys() {
        return List.copyOf(documentKeys);
    }

    /** @return the yq path of a path ({@code .db.pool}, {@code .tags[0]}; a document index is left out) */
    public static String yqPath(List<Object> path, boolean several) {
        StringBuilder out = new StringBuilder();
        for (int i = several ? 1 : 0; i < path.size(); i++) {
            Object segment = path.get(i);
            if (segment instanceof Integer index) {
                out.append('[').append(index).append(']');
            } else {
                String key = String.valueOf(segment);
                out.append(key.matches("[A-Za-z_][A-Za-z0-9_]*") ? "." + key : ".\"" + key.replace("\"", "\\\"") + "\"");
            }
        }
        return out.isEmpty() ? "." : out.toString();
    }
}
