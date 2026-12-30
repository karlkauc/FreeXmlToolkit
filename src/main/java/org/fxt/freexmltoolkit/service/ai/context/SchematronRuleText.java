package org.fxt.freexmltoolkit.service.ai.context;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.util.SecureXmlFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The Schematron rule behind a finding, as written in the rule file: the context, the variables it uses, the test, the
 * message and the diagnostics. A finding itself carries only the test and a message with values of the document filled
 * in; here {@code sch:value-of} stays an expression, so the text holds no document value and may be sent at every
 * {@link DataLevel}. Comments are left out. Included files are read only from the folder of the rule file or below.
 */
final class SchematronRuleText {

    private static final Logger LOGGER = LogManager.getLogger(SchematronRuleText.class);

    /** Rules with the same test, when the message does not tell them apart. */
    private static final int MAX_RULES = 3;
    private static final int MAX_CHARS = 4_000;
    private static final int MAX_FILES = 50;
    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    private static final Pattern VARIABLE = Pattern.compile("\\$([\\p{L}_][\\p{L}\\p{N}_.\\-]*)");

    private final List<Element> asserts = new ArrayList<>();
    private final Map<String, Element> diagnostics = new LinkedHashMap<>();
    private final List<Element> globals = new ArrayList<>();
    private final Set<Path> read = new LinkedHashSet<>();
    private final Path folder;

    private SchematronRuleText(Path folder) {
        this.folder = folder;
    }

    /**
     * The rule that reported {@code problem}, or empty when the file cannot be read or has no such test (the finding may
     * come from another Schematron than the active one).
     */
    static Optional<String> of(Path schematron, ValidationProblemFacts problem) {
        if (schematron == null || problem.rule() == null || problem.rule().isBlank()) {
            return Optional.empty();
        }
        Path file = schematron.toAbsolutePath().normalize();
        SchematronRuleText rules = new SchematronRuleText(file.getParent());
        rules.read(file);
        String test = squash(problem.rule());
        List<Element> found = rules.asserts.stream().filter(a -> squash(a.getAttribute("test")).equals(test)).toList();
        if (found.size() > 1) {
            String message = squash(problem.message());
            List<Element> same = found.stream().filter(a -> messagePattern(a).matcher(message).find()).toList();
            found = same.isEmpty() ? found : same;
        }
        if (found.isEmpty()) {
            return Optional.empty();
        }
        String text = String.join("\n\n", found.stream().limit(MAX_RULES).map(rules::describe).distinct().toList());
        return Optional.of(text.length() <= MAX_CHARS ? text : text.substring(0, MAX_CHARS) + "…");
    }

    private void read(Path file) {
        if (read.size() >= MAX_FILES || !read.add(file)) {
            return;
        }
        try {
            if (Files.size(file) > MAX_FILE_BYTES) {
                return;
            }
            collect(SecureXmlFactory.createSecureDocumentBuilder(true).parse(file.toFile()).getDocumentElement(), file);
        } catch (Exception e) {
            LOGGER.debug("No rule text from {}", file.getFileName(), e); // the request goes without it
        }
    }

    private void collect(Element element, Path file) {
        switch (element.getLocalName()) {
            case "assert", "report" -> asserts.add(element);
            case "diagnostic" -> diagnostics.putIfAbsent(element.getAttribute("id"), element);
            case "let", "param" -> {
                if (element.getParentNode() instanceof Element parent && "schema".equals(parent.getLocalName())) {
                    globals.add(element);
                }
            }
            case "include", "extends" -> {
                String href = element.getAttribute("href").replaceFirst("#.*$", "");
                if (!href.isBlank() && !href.contains(":")) {
                    include(file, href);
                }
            }
            default -> {
                // its children are looked at below
            }
        }
        children(element).forEach(child -> collect(child, file));
    }

    private void include(Path from, String href) {
        try {
            Path target = from.resolveSibling(href).toRealPath();
            if (target.startsWith(folder.toRealPath())) {
                read(target);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Include not read for the rule text", e);
        }
    }

    private String describe(Element assertion) {
        StringBuilder text = new StringBuilder();
        List<Element> variables = new ArrayList<>();
        for (Node n = assertion.getParentNode(); n instanceof Element parent; n = n.getParentNode()) {
            if ("rule".equals(parent.getLocalName()) && parent.hasAttribute("context")) {
                text.append("rule context: ").append(squash(parent.getAttribute("context"))).append('\n');
            }
            children(parent).filter(e -> "let".equals(e.getLocalName()) && !"schema".equals(parent.getLocalName()))
                    .forEach(variables::add);
        }
        variables.addAll(globals);
        String message = content(assertion);
        List<String> notes = new ArrayList<>();
        for (String id : assertion.getAttribute("diagnostics").strip().split("\\s+")) {
            if (diagnostics.containsKey(id)) {
                notes.add(content(diagnostics.get(id)));
            }
        }
        for (Element variable : used(variables, assertion.getAttribute("test") + " " + message + " "
                + String.join(" ", notes))) {
            String value = variable.hasAttribute("value") ? variable.getAttribute("value") : variable.getAttribute("select");
            text.append("variable $").append(variable.getAttribute("name")).append(" = ")
                    .append(squash(value.isBlank() ? content(variable) : value)).append('\n');
        }
        text.append("report".equals(assertion.getLocalName()) ? "reported when: " : "must be true: ")
                .append(squash(assertion.getAttribute("test"))).append("\nmessage: ").append(message);
        notes.forEach(note -> text.append("\nnote: ").append(note));
        return text.toString();
    }

    /** The variables {@code expression} uses, also through other variables, in the order of the declaration list. */
    private static List<Element> used(List<Element> variables, String expression) {
        Set<Element> used = new LinkedHashSet<>();
        Deque<String> open = new ArrayDeque<>(List.of(expression));
        while (!open.isEmpty()) {
            Matcher m = VARIABLE.matcher(open.pop());
            while (m.find()) {
                String name = m.group(1);
                variables.stream().filter(v -> name.equals(v.getAttribute("name"))).findFirst().filter(used::add)
                        .ifPresent(v -> open.push(v.getAttribute("value") + " " + v.getAttribute("select") + " "
                                + content(v)));
            }
        }
        return variables.stream().filter(used::contains).toList();
    }

    /** The text of a message with its expressions in braces; comments do not count. */
    private static String content(Element element) {
        StringBuilder text = new StringBuilder();
        for (Node n = element.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
                text.append(n.getNodeValue());
            } else if (n instanceof Element child) {
                text.append(switch (child.getLocalName()) {
                    case "value-of" -> "{" + child.getAttribute("select") + "}";
                    case "name" -> "{name(" + child.getAttribute("path") + ")}";
                    default -> content(child);
                });
            }
        }
        return squash(text.toString());
    }

    /** The message of an assert as a pattern: its fixed words in order, anything where an expression stands. */
    private static Pattern messagePattern(Element assertion) {
        StringBuilder pattern = new StringBuilder("(?s)");
        for (String fixed : content(assertion).split("\\{[^}]*\\}", -1)) {
            pattern.append(pattern.length() > 4 ? ".*" : "").append(Pattern.quote(fixed.strip()));
        }
        return Pattern.compile(pattern.toString());
    }

    private static java.util.stream.Stream<Element> children(Element parent) {
        List<Element> children = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element child) {
                children.add(child);
            }
        }
        return children.stream();
    }

    private static String squash(String text) {
        return text == null ? "" : text.strip().replaceAll("\\s+", " ");
    }
}
