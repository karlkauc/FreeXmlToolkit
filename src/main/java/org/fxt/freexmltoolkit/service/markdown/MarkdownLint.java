package org.fxt.freexmltoolkit.service.markdown;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * The checks of a Markdown text: links and images to local files that do not exist, anchors
 * ({@code #id}) that no heading has - in the document or in the linked Markdown file - images
 * without alternative text, references that are not defined or defined but not used, skipped heading
 * levels, more than one top-level heading, ids used twice, table rows with another number of cells,
 * code fences never closed, and front matter that is not valid YAML.
 */
public final class MarkdownLint {

    /** A finding at a line (and column, 0 = the whole line); {@code severity} is {@code error}, {@code warning} or {@code info}. */
    public record Finding(int line, int column, String severity, String message, String code) {

        Finding(int line, String severity, String message, String code) {
            this(line, 0, severity, message, code);
        }
    }

    private MarkdownLint() {
    }

    /**
     * @param index   the document
     * @param baseDir the folder relative links resolve against, or {@code null} (not checked then)
     * @param reader  reads a linked Markdown file (for its anchors), or returns {@code null}
     */
    public static List<Finding> check(MarkdownIndex index, Path baseDir, Function<Path, String> reader) {
        List<Finding> findings = new ArrayList<>();
        for (MarkdownIndex.LinkInfo link : index.links()) {
            String url = index.urlOf(link);
            if (link.reference() != null && !link.defined() && index.reference(link.reference()) == null) {
                findings.add(new Finding(link.line(), index.columnOf(link.start()), "warning",
                        I18n.t("MarkdownLint.undefined-reference", link.reference()), "reference"));
                continue;
            }
            if (link.image() && link.text().isBlank()) {
                findings.add(new Finding(link.line(), index.columnOf(link.start()), "warning", I18n.t("MarkdownLint.missing-alt"), "alt"));
            }
            if (url == null || url.isBlank()) {
                if (link.reference() == null) {
                    findings.add(new Finding(link.line(), index.columnOf(link.start()), "warning", I18n.t("MarkdownLint.empty-link"), "empty"));
                }
                continue;
            }
            String problem = targetProblem(index, url, baseDir, reader);
            if (problem != null) {
                findings.add(new Finding(link.line(), index.columnOf(link.start()), "warning", problem, "target"));
            }
        }
        for (MarkdownIndex.ReferenceInfo reference : index.references()) {
            if (index.usesOf(reference).isEmpty()) {
                findings.add(new Finding(reference.line(), "info", I18n.t("MarkdownLint.unused-reference", reference.label()), "unused"));
            }
        }
        int last = 0;
        int h1 = 0;
        Set<String> explicit = new HashSet<>();
        for (MarkdownIndex.Heading h : index.headings()) {
            if (last > 0 && h.level() > last + 1) {
                findings.add(new Finding(h.line(), "info", I18n.t("MarkdownLint.heading-skip", h.level(), last), "heading"));
            }
            last = h.level();
            if (h.level() == 1 && ++h1 == 2) {
                findings.add(new Finding(h.line(), "info", I18n.t("MarkdownLint.several-h1"), "h1"));
            }
            if (h.explicitId() && !explicit.add(h.id())) {
                findings.add(new Finding(h.line(), "warning", I18n.t("MarkdownLint.duplicate-id", h.id()), "id"));
            }
        }
        for (MarkdownIndex.Table table : index.tables()) {
            for (List<MarkdownIndex.Cell> row : table.rows()) {
                if (!row.isEmpty() && row.size() != table.columns()) {
                    findings.add(new Finding(index.lineOf(row.get(0).start()), "warning",
                            I18n.t("MarkdownLint.table-cells", row.size(), table.columns()), "table"));
                }
            }
        }
        for (MarkdownIndex.CodeBlock block : index.codeBlocks()) {
            if (block.fenced() && !block.closed()) {
                findings.add(new Finding(block.line(), "warning", I18n.t("MarkdownLint.unclosed-fence"), "fence"));
            }
        }
        MarkdownIndex.FrontMatter front = index.frontMatter();
        if (front != null) {
            var yaml = org.fxt.freexmltoolkit.service.yaml.YamlDocument.parse(front.yaml());
            if (!yaml.isValid()) {
                findings.add(new Finding(front.yamlLine() + Math.max(0, yaml.problem().line() - 1), "error",
                        I18n.t("MarkdownLint.front-matter", yaml.problem().message()), "frontmatter"));
            }
        }
        return findings;
    }

    /** @return why a link target does not exist (a file, an anchor), or {@code null} (also for web addresses) */
    public static String targetProblem(MarkdownIndex index, String url, Path baseDir, Function<Path, String> reader) {
        String target = url.trim();
        if (target.startsWith("<") && target.endsWith(">")) {
            target = target.substring(1, target.length() - 1);
        }
        if (target.matches("(?i)[a-z][a-z0-9+.-]*:.*") || target.startsWith("//")) {
            return null; // http:, mailto: …
        }
        int hash = target.indexOf('#');
        String file = hash < 0 ? target : target.substring(0, hash);
        String anchor = hash < 0 ? null : target.substring(hash + 1);
        int query = file.indexOf('?');
        if (query >= 0) {
            file = file.substring(0, query);
        }
        if (file.isEmpty()) {
            return anchor == null || anchor.isEmpty() || index.heading(anchor) != null ? null
                    : I18n.t("MarkdownLint.missing-anchor", "#" + anchor);
        }
        if (baseDir == null) {
            return null;
        }
        Path path;
        try {
            path = baseDir.resolve(java.net.URLDecoder.decode(file.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8)).normalize();
        } catch (RuntimeException e) {
            return null;
        }
        if (!Files.exists(path)) {
            return I18n.t("MarkdownLint.missing-file", file);
        }
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (anchor != null && !anchor.isEmpty() && (name.endsWith(".md") || name.endsWith(".markdown")) && reader != null) {
            String other = reader.apply(path);
            if (other != null && MarkdownIndex.of(other).heading(anchor) == null) {
                return I18n.t("MarkdownLint.missing-anchor-in", "#" + anchor, path.getFileName());
            }
        }
        return null;
    }

    /** @return a Markdown file's text (≤ 1 MB), or {@code null} */
    public static String readSmall(Path file) {
        try {
            return Files.isRegularFile(file) && Files.size(file) <= 1024 * 1024 ? Files.readString(file) : null;
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }
}
