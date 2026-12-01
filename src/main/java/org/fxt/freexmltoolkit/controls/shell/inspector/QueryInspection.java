package org.fxt.freexmltoolkit.controls.shell.inspector;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.xpath.XPathFunctionLibrary;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.query.XQueryIndex;
import org.fxt.freexmltoolkit.service.standards.XPathVersion;

/**
 * What the Properties pane shows for the caret of an XQuery / XPath document, without UI: the
 * construct at the caret ({@link XQueryIndex#at}) as a header (name, kind, type, icon), a
 * description (xqDoc comment, signature, the catalog text of a built-in function or keyword), and
 * the connections - where a variable or function is declared and used, what a function calls,
 * what an import or namespace brings in - or, away from any construct, an overview of the module.
 */
final class QueryInspection {

    /**
     * A link: to a line of the document ({@code line > 0}, no file), to a file (at {@code line} when
     * given), to a web address, or nothing (a warning).
     */
    record Link(String text, int line, Path file, String url) {

        Link(String text, int line, Path file) {
            this(text, line, file, null);
        }

        boolean actionable() {
            return line > 0 || file != null || url != null;
        }

        /** @return whether it marks something missing (shown with a warning icon); {@code line -1} is plain text */
        boolean missing() {
            return !actionable() && line == 0;
        }
    }

    /** A part of the XQUERY section. */
    sealed interface Item permits Row, Links {
    }

    /** A label with a value. */
    record Row(String label, String value) implements Item {
    }

    /** A label with a count and links; {@code warn} marks a list that signals a problem. */
    record Links(String label, List<Link> links, boolean warn) implements Item {
    }

    /**
     * The result.
     *
     * @param firstLine  first line whose problems belong to it
     * @param lastLine   last line whose problems belong to it
     * @param debugLine  the line a breakpoint goes on
     * @param overview   whether it is the module overview (no construct at the caret)
     */
    record Result(String name, String kind, String type, String icon, String description, List<Item> items,
                  int firstLine, int lastLine, int debugLine, boolean overview) {
    }

    private final XQueryIndex index;
    private final boolean xquery;
    private final Path file;
    private final XPathVersion runXPath;
    private final List<Item> items = new ArrayList<>();

    private QueryInspection(XQueryIndex index, boolean xquery, Path file, XPathVersion runXPath) {
        this.index = index;
        this.xquery = xquery;
        this.file = file;
        this.runXPath = runXPath;
    }

    /**
     * @param text     the document's text
     * @param caret    the caret offset
     * @param xquery   XQuery ({@code true}) or XPath
     * @param file     the document's file (module locations), or {@code null}
     * @param runXPath the XPath version the query runs with (built-in functions it lacks are named), or {@code null}
     */
    static Result inspect(String text, int caret, boolean xquery, Path file, XPathVersion runXPath) {
        XQueryIndex index = XQueryIndex.of(text);
        return new QueryInspection(index, xquery, file, runXPath).inspect(caret);
    }

    private Result inspect(int caret) {
        XQueryIndex.Hit hit = index.at(caret);
        int line = index.lineOf(caret);
        if (hit == null) {
            return overview(line);
        }
        int first = index.lineOf(hit.start());
        int last = index.lineOf(Math.max(hit.start(), hit.end() - 1));
        return switch (hit.kind()) {
            case VARIABLE -> variable((XQueryIndex.Variable) hit.item(), null, first);
            case REFERENCE -> reference((XQueryIndex.Reference) hit.item(), first);
            case FUNCTION -> {
                XQueryIndex.Function f = (XQueryIndex.Function) hit.item();
                yield function(f, f.bodyStart() >= 0 && caret > f.bodyStart() ? line : first);
            }
            case CALL -> call((XQueryIndex.Call) hit.item(), first);
            case KEYWORD -> keyword((String) hit.item(), hit.start(), first, line);
            case NAMESPACE -> namespace((XQueryIndex.Namespace) hit.item(), first, last);
            case IMPORT -> importStatement((XQueryIndex.Import) hit.item(), first, last);
            case OPTION -> option((XQueryIndex.Option) hit.item(), first, last);
            case CONSTRUCTOR -> constructor((XQueryIndex.Constructor) hit.item(), line);
            case VERSION, MODULE -> overview(line);
        };
    }

    // ----- constructs ---------------------------------------------------------------------------

    private Result variable(XQueryIndex.Variable v, XQueryIndex.Reference at, int line) {
        String kind = I18n.t("InspectorPanel.xq-kind-" + (v.external() ? "external" : v.global() ? "global" : v.binder()));
        StringBuilder description = new StringBuilder();
        if (v.doc() != null && !v.doc().isBlank()) {
            description.append(v.doc());
        } else {
            description.append(I18n.t("InspectorPanel.xq-desc-" + (v.global() ? "global" : v.binder())));
        }
        if (v.external()) {
            description.append("\n\n").append(I18n.t("InspectorPanel.xq-desc-external"));
        }
        if (at != null) {
            items.add(new Links(I18n.t("InspectorPanel.xq-declared"),
                    List.of(new Link("$" + v.name() + " (" + kind + ")", v.line(), null)), false));
        }
        if (v.binder().equals("param")) {
            XQueryIndex.Function owner = index.functions().stream()
                    .filter(f -> f.bodyStart() >= 0 && v.scopeStart() == f.bodyStart()).findFirst().orElse(null);
            if (owner != null) {
                items.add(new Links(I18n.t("InspectorPanel.xq-parameter-of"),
                        List.of(new Link(owner.key(), owner.line(), null)), false));
            }
        }
        List<XQueryIndex.Reference> uses = index.usesOf(v).stream().filter(r -> at == null || r.start() != at.start()).toList();
        items.add(new Links(I18n.t(at == null ? "InspectorPanel.xq-used-by" : "InspectorPanel.xq-other-uses"),
                uses.stream().map(r -> new Link("$" + r.name() + " · " + where(r.start()), r.line(), null)).toList(),
                false));
        return new Result("$" + v.name(), at == null ? kind : I18n.t("InspectorPanel.xq-kind-reference"), v.type(),
                "bi-currency-dollar", description.toString(), List.copyOf(items), line, line, line, false);
    }

    private Result reference(XQueryIndex.Reference ref, int line) {
        XQueryIndex.Variable v = index.declarationOf(ref);
        if (v != null) {
            return variable(v, ref, line);
        }
        String prefix = prefixOf(ref.name());
        items.add(new Links(I18n.t("InspectorPanel.xq-declared"), List.of(new Link(I18n.t(prefix != null
                && importOf(prefix) != null ? "InspectorPanel.xq-from-import" : "InspectorPanel.xq-not-declared"), 0, null)),
                prefix == null || importOf(prefix) == null));
        addImportLink(prefix);
        List<XQueryIndex.Reference> others = index.references().stream()
                .filter(r -> r.name().equals(ref.name()) && r.start() != ref.start()).toList();
        items.add(new Links(I18n.t("InspectorPanel.xq-other-uses"),
                others.stream().map(r -> new Link("$" + r.name() + " · " + where(r.start()), r.line(), null)).toList(), false));
        return new Result("$" + ref.name(), I18n.t("InspectorPanel.xq-kind-reference"), null, "bi-currency-dollar",
                I18n.t("InspectorPanel.xq-desc-unresolved"), List.copyOf(items), line, line, line, false);
    }

    private Result function(XQueryIndex.Function f, int debugLine) {
        StringBuilder description = new StringBuilder();
        if (f.doc() != null && !f.doc().isBlank()) {
            description.append(f.doc()).append("\n\n");
        }
        description.append(f.signature());
        if (f.bodyStart() < 0) {
            description.append("\n\n").append(I18n.t("InspectorPanel.xq-desc-external-function"));
        }
        if (!f.annotations().isEmpty()) {
            items.add(new Row(I18n.t("InspectorPanel.xq-annotations"),
                    String.join(" ", f.annotations().stream().map(a -> "%" + a).toList())));
        }
        for (XQueryIndex.Param p : f.params()) {
            items.add(new Row("$" + p.name(), p.type() == null ? "item()*" : p.type()));
        }
        if (f.returnType() != null) {
            items.add(new Row(I18n.t("InspectorPanel.xq-returns"), f.returnType()));
        }
        List<XQueryIndex.Call> callers = index.callsOf(f);
        boolean recursive = callers.stream().anyMatch(c -> c.start() > f.bodyStart() && c.start() < f.bodyEnd());
        items.add(new Links(I18n.t("InspectorPanel.xq-called-by"), callers.stream()
                .map(c -> new Link(where(c.start()) + (c.reference() ? " (#" + c.arity() + ")" : ""), c.line(), null)).toList(),
                false));
        if (f.bodyStart() >= 0) {
            Map<String, Link> inside = new LinkedHashMap<>();
            for (XQueryIndex.Call c : index.calls()) {
                if (c.start() > f.bodyStart() && c.start() < f.bodyEnd()) {
                    XQueryIndex.Function target = index.declarationOf(c);
                    inside.putIfAbsent(c.key(), target != null ? new Link(c.key(), target.line(), null)
                            : new Link(c.key(), c.line(), null));
                }
            }
            items.add(new Links(I18n.t("InspectorPanel.xq-calls"), List.copyOf(inside.values()), false));
        }
        String kind = I18n.t(f.bodyStart() < 0 ? "InspectorPanel.xq-kind-external-function" : "InspectorPanel.xq-kind-function")
                + (recursive ? " · " + I18n.t("InspectorPanel.xq-recursive") : "");
        int first = f.line();
        return new Result(f.name() + "#" + f.arity(), kind, f.returnType(), "bi-braces", description.toString(),
                List.copyOf(items), first, first, debugLine, false);
    }

    private Result call(XQueryIndex.Call call, int line) {
        XQueryIndex.Function declared = index.declarationOf(call);
        String kind = I18n.t(call.reference() ? "InspectorPanel.xq-kind-function-reference" : "InspectorPanel.xq-kind-call")
                + " · " + I18n.t("InspectorPanel.xq-arguments", call.arity());
        if (declared != null) {
            items.add(new Links(I18n.t("InspectorPanel.xq-declared"), List.of(new Link(declared.key(), declared.line(), null)), false));
            List<XQueryIndex.Call> others = index.callsOf(declared).stream().filter(c -> c.start() != call.start()).toList();
            items.add(new Links(I18n.t("InspectorPanel.xq-other-calls"),
                    others.stream().map(c -> new Link(where(c.start()), c.line(), null)).toList(), false));
            String description = (declared.doc() == null || declared.doc().isBlank() ? "" : declared.doc() + "\n\n")
                    + declared.signature();
            return new Result(call.name(), kind, declared.returnType(), "bi-box-arrow-in-right", description,
                    List.copyOf(items), line, line, line, false);
        }
        String prefix = prefixOf(call.name());
        var builtin = isBuiltinPrefix(prefix) ? XPathFunctionLibrary.describe(call.name()).orElse(null) : null;
        if (builtin != null) {
            StringBuilder description = new StringBuilder(builtin.description());
            builtin.signatures().forEach(sig -> description.append("\n").append(sig));
            if (runXPath != null && builtin.since() != null && builtin.since().compareTo(runXPath) > 0) {
                description.append("\n\n").append(I18n.t("InspectorPanel.xq-needs-version", builtin.since().cliValue(),
                        runXPath.cliValue()));
            }
            items.add(new Row(I18n.t("InspectorPanel.xq-since"), "XPath " + builtin.since().cliValue()));
            addOtherCalls(call);
            return new Result(call.name(), I18n.t("InspectorPanel.xq-kind-builtin") + " · "
                    + I18n.t("InspectorPanel.xq-arguments", call.arity()), builtin.returnType(), "bi-box-arrow-in-right",
                    description.toString(), List.copyOf(items), line, line, line, false);
        }
        List<XQueryIndex.Function> named = index.functionsNamed(call.name());
        XQueryIndex.Import imp = prefix == null ? null : importOf(prefix);
        String description;
        if (!named.isEmpty()) {
            description = I18n.t("InspectorPanel.xq-desc-wrong-arity", call.arity(),
                    String.join(", ", named.stream().map(f -> Integer.toString(f.arity())).toList()));
            items.add(new Links(I18n.t("InspectorPanel.xq-declared"),
                    named.stream().map(f -> new Link(f.key(), f.line(), null)).toList(), true));
        } else if (imp != null) {
            description = I18n.t("InspectorPanel.xq-desc-imported-function", imp.uri());
            addImportLink(prefix);
        } else {
            description = I18n.t("InspectorPanel.xq-desc-unknown-function");
        }
        addOtherCalls(call);
        return new Result(call.name(), kind, null, "bi-box-arrow-in-right", description, List.copyOf(items), line, line,
                line, false);
    }

    private void addOtherCalls(XQueryIndex.Call call) {
        List<XQueryIndex.Call> others = index.calls().stream()
                .filter(c -> c.key().equals(call.key()) && c.start() != call.start()).toList();
        items.add(new Links(I18n.t("InspectorPanel.xq-other-calls"),
                others.stream().map(c -> new Link(where(c.start()), c.line(), null)).toList(), false));
    }

    private Result keyword(String keyword, int offset, int first, int line) {
        String key = "InspectorPanel.xq-kw-" + keyword.replace(' ', '-');
        String description = I18n.or(key, XPathFunctionLibrary.keywordDescription(keyword));
        XQueryIndex.Function in = index.functionAt(offset);
        if (in != null) {
            items.add(new Links(I18n.t("InspectorPanel.xq-inside"), List.of(new Link(in.key(), in.line(), null)), false));
        }
        return new Result(keyword, I18n.t("InspectorPanel.xq-kind-keyword"), null, "bi-signpost",
                description == null ? "" : description, List.copyOf(items), first, first, line, false);
    }

    private Result namespace(XQueryIndex.Namespace ns, int first, int last) {
        items.add(new Row(I18n.t("InspectorPanel.xq-namespace"), ns.uri() == null ? "" : ns.uri()));
        if (!ns.prefix().isEmpty()) {
            items.add(new Links(I18n.t("InspectorPanel.xq-used-by"), prefixUses(ns.prefix()), false));
        }
        return new Result(ns.prefix().isEmpty() ? ns.source() : ns.prefix(), I18n.t("InspectorPanel.xq-kind-namespace"),
                null, "bi-at", I18n.t(ns.prefix().isEmpty() ? "InspectorPanel.xq-desc-default-namespace"
                        : "InspectorPanel.xq-desc-namespace"), List.copyOf(items), first, last, first, false);
    }

    private Result importStatement(XQueryIndex.Import imp, int first, int last) {
        items.add(new Row(I18n.t("InspectorPanel.xq-namespace"), imp.uri() == null ? "" : imp.uri()));
        if (imp.prefix() != null) {
            items.add(new Row(I18n.t("InspectorPanel.xq-prefix"), imp.prefix()));
        }
        items.add(new Links(I18n.t("InspectorPanel.xq-locations"), locationLinks(imp), false));
        if (imp.prefix() != null) {
            items.add(new Links(I18n.t("InspectorPanel.xq-used-by"), prefixUses(imp.prefix()), false));
        }
        boolean module = imp.kind().equals("module");
        return new Result(imp.prefix() != null ? imp.prefix() : imp.uri(),
                I18n.t(module ? "InspectorPanel.xq-kind-import-module" : "InspectorPanel.xq-kind-import-schema"), null,
                "bi-box-seam", I18n.t(module ? "InspectorPanel.xq-desc-import-module" : "InspectorPanel.xq-desc-import-schema"),
                List.copyOf(items), first, last, first, false);
    }

    private Result option(XQueryIndex.Option o, int first, int last) {
        items.add(new Row(I18n.t("InspectorPanel.xq-value"), o.value() == null ? "" : o.value()));
        return new Result(o.name(), I18n.t("InspectorPanel.xq-kind-option"), null, "bi-gear",
                I18n.t("InspectorPanel.xq-desc-option"), List.copyOf(items), first, last, first, false);
    }

    private Result constructor(XQueryIndex.Constructor c, int line) {
        String prefix = prefixOf(c.name());
        if (prefix != null) {
            String uri = index.namespaceOf(prefix);
            items.add(new Row(I18n.t("InspectorPanel.xq-namespace"), uri != null ? uri : I18n.t("InspectorPanel.xq-undeclared-prefix")));
        }
        XQueryIndex.Function in = index.functionAt(c.start());
        items.add(new Links(I18n.t("InspectorPanel.xq-inside"), List.of(in != null ? new Link(in.key(), in.line(), null)
                : new Link(where(c.start()), 0, null)), false));
        return new Result("<" + c.name() + ">", I18n.t("InspectorPanel.xq-kind-constructor"), null, "bi-code-slash",
                I18n.t("InspectorPanel.xq-desc-constructor"), List.copyOf(items), c.line(), c.line(), line, false);
    }

    // ----- module overview -----------------------------------------------------------------------

    private Result overview(int line) {
        if (index.version() != null) {
            items.add(new Row(I18n.t("InspectorPanel.xq-version"), "XQuery " + index.version()
                    + (index.encoding() == null ? "" : " · " + index.encoding())));
        }
        if (index.module() != null) {
            items.add(new Row(I18n.t("InspectorPanel.xq-module"), index.module().prefix() + " = " + index.module().uri()));
        }
        if (!index.imports().isEmpty()) {
            items.add(new Links(I18n.t("InspectorPanel.xq-imports"), index.imports().stream()
                    .map(i -> new Link((i.prefix() != null ? i.prefix() + " = " : "") + i.uri(), i.line(), null)).toList(), false));
        }
        List<XQueryIndex.Namespace> declared = index.namespaces().stream().filter(n -> n.source().equals("declare")).toList();
        if (!declared.isEmpty()) {
            items.add(new Links(I18n.t("InspectorPanel.xq-namespaces"), declared.stream()
                    .map(n -> new Link(n.prefix() + " = " + n.uri(), n.line(), null)).toList(), false));
        }
        List<XQueryIndex.Variable> externals = index.globals().stream().filter(XQueryIndex.Variable::external).toList();
        if (xquery) {
            items.add(new Links(I18n.t("InspectorPanel.xq-externals"), externals.stream()
                    .map(v -> new Link("$" + v.name() + (v.type() == null ? "" : " as " + v.type()), v.line(), null)).toList(),
                    false));
        }
        List<XQueryIndex.Variable> globals = index.globals().stream().filter(v -> !v.external()).toList();
        if (!globals.isEmpty()) {
            items.add(new Links(I18n.t("InspectorPanel.xq-globals"), globals.stream()
                    .map(v -> new Link("$" + v.name() + (v.type() == null ? "" : " as " + v.type()), v.line(), null)).toList(),
                    false));
        }
        if (xquery) {
            items.add(new Links(I18n.t("InspectorPanel.xq-functions"), index.functions().stream()
                    .map(f -> new Link(f.key(), f.line(), null)).toList(), false));
        }
        if (xquery && !index.library() && index.prologEnd() > 0 && index.bodyStart() >= 0) {
            int bodyLine = index.lineOf(index.bodyStart());
            items.add(new Links(I18n.t("InspectorPanel.xq-body"), List.of(new Link(I18n.t("InspectorPanel.xq-body-starts"),
                    bodyLine, null)), false));
        }
        String name = !xquery ? I18n.t("InspectorPanel.xq-xpath")
                : I18n.t(index.library() ? "InspectorPanel.xq-library-module" : "InspectorPanel.xq-main-module");
        String description = I18n.t(!xquery ? "InspectorPanel.xq-desc-xpath"
                : index.library() ? "InspectorPanel.xq-desc-library" : "InspectorPanel.xq-desc-main");
        return new Result(name, xquery ? "XQuery" + (index.version() == null ? "" : " " + index.version()) : "XPath", null,
                xquery ? "bi-file-earmark-code" : "bi-code-square", description, List.copyOf(items), line, line, line, true);
    }

    // ----- helpers -------------------------------------------------------------------------------

    /** "local:total#1", "query body" or "prolog": where an offset lies. */
    private String where(int offset) {
        XQueryIndex.Function f = index.functionAt(offset);
        if (f != null) {
            return f.key();
        }
        return I18n.t(offset < index.prologEnd() ? "InspectorPanel.xq-prolog" : "InspectorPanel.xq-query-body");
    }

    private static String prefixOf(String qname) {
        int colon = qname == null ? -1 : qname.indexOf(':');
        return colon < 0 || qname.startsWith("Q{") ? null : qname.substring(0, colon);
    }

    private boolean isBuiltinPrefix(String prefix) {
        return prefix == null || List.of("fn", "math", "map", "array", "xs").contains(prefix)
                && index.namespaceOf(prefix) == null;
    }

    private XQueryIndex.Import importOf(String prefix) {
        return index.imports().stream().filter(i -> prefix.equals(i.prefix())).findFirst().orElse(null);
    }

    private void addImportLink(String prefix) {
        XQueryIndex.Import imp = prefix == null ? null : importOf(prefix);
        if (imp != null) {
            List<Link> links = new ArrayList<>(List.of(new Link("import " + imp.prefix() + " = " + imp.uri(), imp.line(), null)));
            links.addAll(locationLinks(imp));
            items.add(new Links(I18n.t("InspectorPanel.xq-module"), links, false));
        }
    }

    /** The module locations of an import as links to open (a missing file is a warning, a URL plain text). */
    private List<Link> locationLinks(XQueryIndex.Import imp) {
        List<Link> links = new ArrayList<>();
        for (String location : imp.locations()) {
            if (file == null || location.matches("(?i)[a-z][a-z0-9+.-]*:.*")) {
                links.add(new Link(location, 0, null));
                continue;
            }
            Path target = file.toAbsolutePath().resolveSibling(location).normalize();
            links.add(Files.isRegularFile(target) ? new Link(location, 0, target)
                    : new Link(I18n.t("InspectorPanel.xslt-missing-module", location), 0, null));
        }
        return links;
    }

    /** Calls, references and constructors that use a prefix. */
    private List<Link> prefixUses(String prefix) {
        List<int[]> uses = new ArrayList<>(); // {offset, line}
        List<String> names = new ArrayList<>();
        String p = prefix + ":";
        index.calls().stream().filter(c -> c.name().startsWith(p)).forEach(c -> {
            uses.add(new int[]{c.start(), c.line()});
            names.add(c.key());
        });
        index.references().stream().filter(r -> r.name().startsWith(p)).forEach(r -> {
            uses.add(new int[]{r.start(), r.line()});
            names.add("$" + r.name());
        });
        index.constructors().stream().filter(c -> c.name().startsWith(p)).forEach(c -> {
            uses.add(new int[]{c.start(), c.line()});
            names.add("<" + c.name() + ">");
        });
        List<Link> links = new ArrayList<>();
        for (int i = 0; i < uses.size(); i++) {
            links.add(new Link(names.get(i), uses.get(i)[1], null));
        }
        return links;
    }
}
