package org.fxt.freexmltoolkit.service.xslt.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Edit;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Random edits on every stylesheet the application ships, one after the other. Each result parses, differs from the text
 * before only inside the edited range, and holds the elements it should; what can be undone by the opposite edit is.
 */
class XsltBlockEditsLosslessTest {

    private static final int EDITS = 200;
    private static final List<NewBlock> NEW = List.of(NewBlock.element("section", NewBlock.element("p")), NewBlock.text(" a < b "),
            NewBlock.value("a[b = 'c']"), NewBlock.loop("x", NewBlock.value(".")), NewBlock.condition("y < 1"),
            NewBlock.choice("z", NewBlock.text("t")), NewBlock.variable("v", "1"), NewBlock.applyTemplates("*"),
            NewBlock.instruction("param", Map.of("name", "new")), NewBlock.instruction("sort", Map.of("select", "s")),
            NewBlock.instruction("when", Map.of("test", "w")), NewBlock.instruction("attribute", Map.of("name", "a")),
            NewBlock.instruction("with-param", Map.of("name", "wp")), NewBlock.template("new"),
            NewBlock.code("<div>\n  <p>a\n b</p>\n</div>"), NewBlock.code("<!-- c -->"));
    private static final List<NewBlock> WRAPPERS = List.of(NewBlock.loop("x"), NewBlock.condition("y"), NewBlock.choice("z"),
            NewBlock.element("section"));

    static Stream<Path> stylesheets() throws IOException {
        return XsltBlockParserExamplesTest.stylesheets();
    }

    @ParameterizedTest
    @MethodSource("stylesheets")
    void randomEdits(Path file) throws IOException {
        Random random = new Random(20261231);
        XsltBlockTree tree = parse(Files.readString(file));
        Map<String, Integer> done = new TreeMap<>();
        int count = 0;
        for (int tries = 0; count < EDITS && tries < EDITS * 50; tries++) {
            List<XsltBlock> blocks = new ArrayList<>();
            collect(tree.root(), blocks);
            XsltBlock block = blocks.get(random.nextInt(blocks.size()));
            XsltBlock target = blocks.get(random.nextInt(blocks.size()));
            Place place = Place.values()[random.nextInt(3)];
            String operation = List.of("insert", "delete", "move", "duplicate", "wrap", "unwrap", "attribute", "text", "rename")
                    .get(random.nextInt(9));
            XsltBlockTree next = switch (operation) {
                case "insert" -> insert(tree, target, place, NEW.get(random.nextInt(NEW.size())));
                case "delete" -> size(block) > blocks.size() / 10 + 3 ? null : delete(tree, block);
                case "move" -> move(tree, some(tree, block, random), target, place);
                case "duplicate" -> size(block) > 40 ? null : duplicate(tree, block);
                case "wrap" -> wrap(tree, some(tree, block, random), WRAPPERS.get(random.nextInt(WRAPPERS.size())));
                case "unwrap" -> unwrap(tree, block);
                case "attribute" -> attribute(tree, block, random);
                case "text" -> text(tree, block);
                default -> rename(tree, block);
            };
            if (next != null) {
                tree = next;
                count++;
                done.merge(operation, 1, Integer::sum);
            }
        }
        assertEquals(EDITS, count, () -> "only " + done);
        assertTrue(done.size() >= 8, () -> "not every operation was tried: " + done);
    }

    private static XsltBlockTree insert(XsltBlockTree tree, XsltBlock target, Place place, NewBlock block) {
        if (XsltBlockRules.insert(tree, target, place, block).isPresent()) {
            return null;
        }
        Edit edit = XsltBlockEdits.insert(tree, target, place, block);
        XsltBlockTree after = apply(tree, edit);
        XsltBlock inserted = selected(after, edit);
        List<XsltBlock> fragment = XsltBlockRules.fragmentTree(tree, BlockSource.styleOf(tree).write(block, "")).root().children();
        assertEquals(fragment.getFirst().name(), inserted.name());
        assertEquals(elements(tree) + fragment.stream().mapToInt(XsltBlockEditsLosslessTest::size).sum(), elements(after));
        boolean wasBlank = place == Place.INTO && !target.isSelfClosing() && target.children().isEmpty();
        if (!wasBlank) { // empty lines between the tags go with the only content
            assertEquals(tree.text(), XsltBlockEdits.delete(after, List.of(inserted)).plan().applyTo(after.text()));
        }
        return after;
    }

    private static XsltBlockTree delete(XsltBlockTree tree, XsltBlock block) {
        if (XsltBlockRules.delete(tree, List.of(block)).isPresent()) {
            return null;
        }
        XsltBlockTree after = apply(tree, XsltBlockEdits.delete(tree, List.of(block)));
        List<XsltBlock> gone = XsltBlockRules.deleted(tree, List.of(block));
        assertEquals(elements(tree) - gone.stream().mapToInt(XsltBlockEditsLosslessTest::size).sum(), elements(after));
        return after;
    }

    private static XsltBlockTree move(XsltBlockTree tree, List<XsltBlock> blocks, XsltBlock target, Place place) {
        if (XsltBlockRules.move(tree, blocks, target, place).isPresent()) {
            return null;
        }
        Edit edit = XsltBlockEdits.move(tree, blocks, target, place);
        XsltBlockTree after = apply(tree, edit);
        assertEquals(tags(tree), tags(after));
        assertEquals(characters(tree), characters(after));
        XsltBlock first = blocks.getFirst();
        XsltBlock moved = selected(after, edit);
        assertEquals(first.name(), moved.name());
        if (first.isElement()) {
            assertEquals(words(first, tree), words(moved, after));
        }
        return after;
    }

    private static XsltBlockTree duplicate(XsltBlockTree tree, XsltBlock block) {
        if (XsltBlockRules.duplicate(tree, block).isPresent()) {
            return null;
        }
        Edit edit = XsltBlockEdits.duplicate(tree, block);
        XsltBlockTree after = apply(tree, edit);
        if (block.isElement()) {
            XsltBlock copy = selected(after, edit);
            assertEquals(block.range().of(tree.text()), copy.range().of(after.text()));
            assertEquals(tree.text(), XsltBlockEdits.delete(after, List.of(copy)).plan().applyTo(after.text()));
        }
        return after;
    }

    private static XsltBlockTree wrap(XsltBlockTree tree, List<XsltBlock> blocks, NewBlock wrapper) {
        if (XsltBlockRules.wrap(tree, blocks, wrapper).isPresent()) {
            return null;
        }
        Edit edit = XsltBlockEdits.wrap(tree, blocks, wrapper);
        XsltBlockTree after = apply(tree, edit);
        XsltBlock outer = selected(after, edit);
        assertEquals(wrapper.instruction() ? tree.instruction(wrapper.name()) : wrapper.name(), outer.name());
        if (wrapper.children().isEmpty()) {
            Optional<String> reason = XsltBlockRules.unwrap(after, outer);
            if (reason.isEmpty()) {
                assertEquals(tree.text(), XsltBlockEdits.unwrap(after, outer).plan().applyTo(after.text()));
            }
        }
        return after;
    }

    private static XsltBlockTree unwrap(XsltBlockTree tree, XsltBlock block) {
        if (XsltBlockRules.unwrap(tree, block).isPresent()) {
            return null;
        }
        Edit edit = XsltBlockEdits.unwrap(tree, block);
        XsltBlockTree after = apply(tree, edit);
        long sorts = block.children().stream().filter(b -> b.name().equals(tree.instruction("sort"))).count();
        assertEquals(elements(tree) - 1 - sorts, elements(after));
        return after;
    }

    private static XsltBlockTree attribute(XsltBlockTree tree, XsltBlock block, Random random) {
        if (block.attributes().isEmpty()) {
            return null;
        }
        XsltBlock.Attr attribute = block.attributes().get(random.nextInt(block.attributes().size()));
        if (attribute.name().startsWith("xmlns") || attribute.name().contains(":")) {
            return null;
        }
        assertTrue(XsltBlockEdits.setAttribute(tree, block, attribute.name(), attribute.value()).plan().isEmpty());
        String value = attribute.value() + " & <\"'>";
        Edit edit = XsltBlockEdits.setAttribute(tree, block, attribute.name(), value);
        XsltBlockTree after = apply(tree, edit);
        XsltBlock changed = selected(after, edit);
        assertEquals(value, changed.attribute(attribute.name()).orElseThrow().value());
        assertEquals(tags(tree).size(), tags(after).size());
        // back again, so that names and expressions stay usable
        XsltBlockTree back = apply(after, XsltBlockEdits.setAttribute(after, changed, attribute.name(), attribute.value()));
        assertEquals(tree.text(), back.text());
        return after;
    }

    private static XsltBlockTree text(XsltBlockTree tree, XsltBlock block) {
        if (block.kind() != BlockKind.TEXT || block.range().isEmpty()) {
            return null;
        }
        String old = XsltBlockParser.decodeText(block.content().of(tree.text()));
        assertTrue(XsltBlockEdits.setText(tree, block, old).plan().isEmpty());
        Edit edit = XsltBlockEdits.setText(tree, block, old + "<&]]>");
        XsltBlockTree after = apply(tree, edit);
        assertEquals(tags(tree), tags(after));
        XsltBlock changed = after.blockAt(edit.selectOffset()).orElseThrow();
        assertEquals(old + "<&]]>", XsltBlockParser.decodeText(changed.content().of(after.text())));
        return after;
    }

    private static XsltBlockTree rename(XsltBlockTree tree, XsltBlock block) {
        if (block.kind() != BlockKind.ELEMENT || XsltBlockRules.rename(tree, block, "renamed").isPresent()) {
            return null;
        }
        XsltBlockTree after = apply(tree, XsltBlockEdits.rename(tree, block, "renamed"));
        assertEquals(elements(tree), elements(after));
        return after;
    }

    // ----- helpers ----------------------------------------------------------

    /** The text as the editor will hold it: one replacement of the edited range. */
    private static XsltBlockTree apply(XsltBlockTree tree, Edit edit) {
        if (edit.plan().isEmpty()) {
            return tree;
        }
        String text = tree.text();
        return parse(text.substring(0, edit.plan().minStart()) + edit.plan().mergedRegion(text)
                + text.substring(edit.plan().maxEnd()));
    }

    private static XsltBlockTree parse(String text) {
        XsltBlockTree tree = XsltBlockParser.parse(text);
        assertNull(tree.error(), () -> tree.error() + "\n" + text);
        return tree;
    }

    private static XsltBlock selected(XsltBlockTree tree, Edit edit) {
        XsltBlock block = tree.blockAt(edit.selectOffset()).orElseThrow();
        assertTrue(!block.isElement() || block.range().start() == edit.selectOffset(), "selects the start of a block");
        return block;
    }

    /** The block, sometimes with the siblings behind it. */
    private static List<XsltBlock> some(XsltBlockTree tree, XsltBlock block, Random random) {
        List<XsltBlock> path = tree.path(block);
        if (path.size() < 2) {
            return List.of(block);
        }
        List<XsltBlock> siblings = path.get(path.size() - 2).children();
        int index = siblings.indexOf(block);
        return List.copyOf(siblings.subList(index, Math.min(siblings.size(), index + 1 + random.nextInt(3))));
    }

    private static void collect(XsltBlock block, List<XsltBlock> all) {
        all.add(block);
        block.children().forEach(child -> collect(child, all));
    }

    /** The number of elements. */
    private static int size(XsltBlock block) {
        return (block.isElement() ? 1 : 0) + block.children().stream().mapToInt(XsltBlockEditsLosslessTest::size).sum();
    }

    private static int elements(XsltBlockTree tree) {
        return size(tree.root());
    }

    /** All start tags as written, sorted; the indentation of attributes may change, and an emptied element is self-closing. */
    private static List<String> tags(XsltBlockTree tree) {
        List<XsltBlock> all = new ArrayList<>();
        collect(tree.root(), all);
        return all.stream().filter(XsltBlock::isElement)
                .map(b -> b.startTag().of(tree.text()).replaceAll("\\s+", " ").replaceAll("/?>$", "")).sorted().toList();
    }

    private static long characters(XsltBlockTree tree) {
        return tree.text().replaceAll("</[^>]*>|/?>", "").chars().filter(c -> !Character.isWhitespace(c)).count();
    }

    private static String words(XsltBlock block, XsltBlockTree tree) {
        return block.range().of(tree.text()).replaceAll("[\\r\\n]+[ \\t]*", "\n");
    }
}
