package org.fxt.freexmltoolkit.service;

import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * The structure of an XProc pipeline for the Properties pane: its steps in document order with
 * their containers (declare-step, for-each, viewport, group, if, choose branches, try / catch /
 * finally), the explicit connections ({@code p:with-input} with {@code p:pipe}, {@code pipe=},
 * {@code href}, {@code p:document}, {@code p:inline}, {@code p:empty}; {@code p:output pipe=}),
 * the declared ports, options and variables, and the uses of {@code $name}. Lines are those of the
 * start tags' ends. Implicit connections (the default readable port) are left to the caller,
 * which knows the steps' primary ports. Lenient: a pipeline that is not well-formed contributes
 * what was read before the error.
 */
public final class XProcIndex {

    private static final String P = "http://www.w3.org/ns/xproc";

    /** Elements of a subpipeline that are not steps. */
    private static final Set<String> NOT_STEPS = Set.of("input", "output", "option", "variable", "with-input",
            "with-option", "documentation", "pipeinfo", "import", "import-functions", "declare-step", "pipe",
            "document", "inline", "empty");
    /** Elements whose children form a subpipeline. */
    private static final Set<String> CONTAINERS = Set.of("declare-step", "for-each", "viewport", "group", "if",
            "choose", "when", "otherwise", "try", "catch", "finally");

    /**
     * A step (or container) of the pipeline.
     *
     * @param id        its number in document order
     * @param type      local name of an XProc step ({@code xslt}), else the qualified name
     * @param xproc     whether it is in the XProc namespace
     * @param name      its {@code name}, or {@code null}
     * @param line      the line of its start tag's end
     * @param container the id of the enclosing container, or -1
     * @param order     its position among the steps of the container (0-based; -1 for branches)
     */
    public record Step(int id, String type, boolean xproc, String name, int line, int container, int order) {

        /** @return its name, or {@code type #order} for an unnamed step */
        public String label() {
            return name != null ? name : (xproc ? "p:" : "") + type + " #" + (order + 1);
        }
    }

    /**
     * An explicit connection of an input port (or of a pipeline output, {@code output} true).
     *
     * @param step     the step whose port is bound (the declare-step for a pipeline output)
     * @param port     the bound port, {@code null} = the primary input
     * @param kind     {@code pipe}, {@code href}, {@code document}, {@code inline}, {@code empty}
     * @param fromStep for a pipe: the step it reads (null = the default readable step)
     * @param fromPort for a pipe: the port it reads (null = its primary output)
     * @param href     for href / document: the URI
     */
    public record Binding(int step, String port, boolean output, String kind, String fromStep, String fromPort,
                          String href, int line) {
    }

    /** A declaration: {@code input}, {@code output} (port name, primary), {@code option}, {@code variable}. */
    public record Declaration(String kind, String name, boolean primary, int container, int line) {
    }

    /** A use of {@code $name}. */
    public record Use(String name, int line) {
    }

    private final List<Step> steps = new ArrayList<>();
    private final List<Binding> bindings = new ArrayList<>();
    private final List<Declaration> declarations = new ArrayList<>();
    private final List<Use> uses = new ArrayList<>();
    private final List<String[]> imports = new ArrayList<>(); // {href, line}

    private static final Pattern VARIABLE_REF = Pattern.compile("\\$([\\p{L}_][\\p{L}\\p{N}_.\\-]*(?::[\\p{L}_][\\p{L}\\p{N}_.\\-]*)?)");

    private XProcIndex() {
    }

    /** @return the index of one pipeline text */
    public static XProcIndex of(String text) {
        XProcIndex index = new XProcIndex();
        index.scan(text == null ? "" : text);
        return index;
    }

    public List<Step> steps() {
        return List.copyOf(steps);
    }

    public List<Binding> bindings() {
        return List.copyOf(bindings);
    }

    public List<Declaration> declarations() {
        return List.copyOf(declarations);
    }

    /** @return the uses of {@code $name} */
    public List<Use> uses(String name) {
        return uses.stream().filter(u -> u.name().equals(name)).toList();
    }

    /** @return the step whose start tag ends on {@code line}, or {@code null} */
    public Step stepAt(int line) {
        return steps.stream().filter(s -> s.line() == line).findFirst().orElse(null);
    }

    /** @return the steps of a container in order (branches of p:choose are left out) */
    public List<Step> stepsIn(int container) {
        return steps.stream().filter(s -> s.container() == container && s.order() >= 0).toList();
    }

    /** @return the step with that name, or {@code null} */
    public Step named(String name) {
        return steps.stream().filter(s -> name.equals(s.name())).findFirst().orElse(null);
    }

    /** @return the step with that id, or {@code null} */
    public Step step(int id) {
        return id < 0 || id >= steps.size() ? null : steps.get(id);
    }

    private record Frame(String local, boolean xproc, int step, boolean container, boolean content) {
    }

    private void scan(String text) {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
        XMLStreamReader reader = null;
        Deque<Frame> open = new ArrayDeque<>();
        java.util.Map<Integer, Integer> counts = new java.util.HashMap<>();
        try {
            reader = factory.createXMLStreamReader(new StringReader(text));
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.END_ELEMENT) {
                    if (!open.isEmpty()) {
                        open.pop();
                    }
                    continue;
                }
                if (event != XMLStreamConstants.START_ELEMENT) {
                    continue;
                }
                Frame parent = open.peek();
                boolean xproc = P.equals(reader.getNamespaceURI());
                String local = reader.getLocalName();
                int line = reader.getLocation().getLineNumber();
                if (parent != null && parent.content()) {
                    open.push(new Frame(local, xproc, parent.step(), false, true)); // inline content: not pipeline markup
                    continue;
                }
                uses(reader, line);
                String type = xproc ? local : qualified(reader);
                boolean isStep = !xproc || !NOT_STEPS.contains(local) || (local.equals("declare-step") && parent == null);
                if (local.equals("declare-step") && xproc && parent != null && !parent.container()) {
                    isStep = false; // a nested declaration in a library
                }
                if (isStep && (parent == null || parent.container())) {
                    int container = parent == null ? -1 : parent.step();
                    boolean branch = xproc && Set.of("when", "otherwise", "catch", "finally").contains(local);
                    int order = branch || container < 0 ? -1 : counts.merge(container, 1, Integer::sum) - 1;
                    int id = steps.size();
                    steps.add(new Step(id, type, xproc, reader.getAttributeValue(null, "name"), line, container, order));
                    boolean container2 = xproc && CONTAINERS.contains(local);
                    open.push(new Frame(local, xproc, id, container2, false));
                    continue;
                }
                int owner = parent == null ? -1 : parent.step();
                if (xproc) {
                    switch (local) {
                        case "input", "output" -> {
                            if (parent != null && parent.local().equals("declare-step") && parent.xproc()) {
                                declarations.add(new Declaration(local, reader.getAttributeValue(null, "port"),
                                        "true".equals(reader.getAttributeValue(null, "primary")), owner, line));
                                if (local.equals("output")) {
                                    pipeShortcut(reader.getAttributeValue(null, "pipe"), owner,
                                            reader.getAttributeValue(null, "port"), true, line);
                                }
                            }
                            open.push(new Frame(local, true, owner, false, local.equals("input")));
                        }
                        case "with-input" -> {
                            String port = reader.getAttributeValue(null, "port");
                            pipeShortcut(reader.getAttributeValue(null, "pipe"), owner, port, false, line);
                            String href = reader.getAttributeValue(null, "href");
                            if (href != null) {
                                bindings.add(new Binding(owner, port, false, "href", null, null, href, line));
                            }
                            open.push(new Frame(local + "|" + (port == null ? "" : port), true, owner, false, false));
                        }
                        case "option", "variable" -> {
                            String name = reader.getAttributeValue(null, "name");
                            if (name != null) {
                                declarations.add(new Declaration(local, name, false, owner, line));
                            }
                            open.push(new Frame(local, true, owner, false, true));
                        }
                        case "pipe", "document", "inline", "empty" -> {
                            if (parent != null && (parent.local().startsWith("with-input") || parent.local().equals("output"))) {
                                String port = parent.local().startsWith("with-input") ? portOf(parent.local())
                                        : null;
                                boolean output = parent.local().equals("output");
                                String step = local.equals("pipe") ? reader.getAttributeValue(null, "step") : null;
                                String fromPort = local.equals("pipe") ? reader.getAttributeValue(null, "port") : null;
                                String href = local.equals("document") ? reader.getAttributeValue(null, "href") : null;
                                bindings.add(new Binding(owner, port, output, local, step, fromPort, href, line));
                            }
                            open.push(new Frame(local, true, owner, false, local.equals("inline")));
                        }
                        case "import", "import-functions" -> {
                            String href = reader.getAttributeValue(null, "href");
                            if (href != null) {
                                imports.add(new String[]{href, Integer.toString(line)});
                            }
                            open.push(new Frame(local, true, owner, false, false));
                        }
                        default -> open.push(new Frame(local, true, owner, false, false));
                    }
                } else {
                    // a foreign element inside a binding is an implicit inline document
                    boolean implicitInline = parent != null && parent.local().startsWith("with-input");
                    if (implicitInline) {
                        bindings.add(new Binding(owner, portOf(parent.local()), false, "inline", null, null, null, line));
                    }
                    open.push(new Frame(local, false, owner, false, true));
                }
            }
        } catch (XMLStreamException | RuntimeException e) {
            // not well-formed: keep what was read
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (XMLStreamException ignored) {
                    // nothing to release
                }
            }
        }
    }

    /** @return the {@code p:import} hrefs with their lines */
    public List<String[]> imports() {
        return List.copyOf(imports);
    }

    private static String portOf(String withInputFrame) {
        String port = withInputFrame.substring(withInputFrame.indexOf('|') + 1);
        return port.isEmpty() ? null : port;
    }

    /** {@code pipe="port@step port2"}: one binding per token. */
    private void pipeShortcut(String value, int owner, String port, boolean output, int line) {
        if (value == null || value.isBlank()) {
            return;
        }
        for (String token : value.trim().split("\\s+")) {
            int at = token.indexOf('@');
            String fromPort = at < 0 ? token : token.substring(0, at);
            String fromStep = at < 0 ? null : token.substring(at + 1);
            bindings.add(new Binding(owner, port, output, "pipe", fromStep == null || fromStep.isEmpty() ? null : fromStep,
                    fromPort.isEmpty() ? null : fromPort, null, line));
        }
    }

    private void uses(XMLStreamReader reader, int line) {
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            String value = reader.getAttributeValue(i);
            if (value != null && value.indexOf('$') >= 0) {
                Matcher m = VARIABLE_REF.matcher(value.replaceAll("'[^']*'|\"[^\"]*\"", "''"));
                while (m.find()) {
                    uses.add(new Use(m.group(1), line));
                }
            }
        }
    }

    private static String qualified(XMLStreamReader reader) {
        String prefix = reader.getPrefix();
        return prefix == null || prefix.isEmpty() ? reader.getLocalName() : prefix + ":" + reader.getLocalName();
    }
}
