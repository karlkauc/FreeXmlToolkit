package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The blocks of one revision of a stylesheet's text. The text stays the only model: a change is made in the text, which is
 * then parsed again.
 *
 * @param text       the text the offsets of the blocks refer to
 * @param xsltPrefix the prefix bound to the XSLT namespace, empty when it is the default namespace, {@code null} when the
 *                   text does not declare it
 * @param root       the root element, or {@code null} when the text is malformed
 * @param error      why there are no blocks, or {@code null}
 */
public record XsltBlockTree(String text, String xsltPrefix, XsltBlock root, ParseError error) {

    /**
     * The first place where the text is not well-formed.
     *
     * @param message in the user's language
     * @param line    from 1
     */
    public record ParseError(String message, int offset, int line) {
    }

    /** @return the innermost block at {@code offset}; empty outside the root element or without blocks */
    public Optional<XsltBlock> blockAt(int offset) {
        if (root == null || !root.range().contains(offset)) {
            return Optional.empty();
        }
        XsltBlock hit = root;
        for (XsltBlock next = hit; next != null; next = childAt(hit, offset)) {
            hit = next;
        }
        return Optional.of(hit);
    }

    /** @return the blocks from the root to {@code block}, both included; empty when it is not in this tree */
    public List<XsltBlock> path(XsltBlock block) {
        List<XsltBlock> path = new ArrayList<>();
        XsltBlock at = root;
        while (at != null) {
            path.add(at);
            if (at.range().equals(block.range())) {
                return List.copyOf(path);
            }
            at = childAt(at, block.range().start());
        }
        return List.of();
    }

    /**
     * The way to {@code block} as positions among the child elements, from the root: the root is the empty path. It finds
     * the same element in another view or in the text parsed again. For text and comments it leads to their parent.
     */
    public List<Integer> indexPath(XsltBlock block) {
        List<XsltBlock> path = path(block);
        List<Integer> indexes = new ArrayList<>();
        for (int i = 1; i < path.size(); i++) {
            XsltBlock step = path.get(i);
            if (!step.isElement()) {
                break;
            }
            int index = 0;
            for (XsltBlock sibling : path.get(i - 1).children()) {
                if (sibling.range().equals(step.range())) {
                    break;
                }
                if (sibling.isElement()) {
                    index++;
                }
            }
            indexes.add(index);
        }
        return List.copyOf(indexes);
    }

    /**
     * The way back from {@link #indexPath}. Inside a block that is shown as code the block itself is the answer.
     *
     * @return the element, or empty when there is none at this place
     */
    public Optional<XsltBlock> element(List<Integer> indexPath) {
        XsltBlock at = root;
        for (int index : indexPath) {
            if (at == null || at.kind() == BlockKind.CODE) {
                break;
            }
            at = at.children().stream().filter(XsltBlock::isElement).skip(index).findFirst().orElse(null);
        }
        return Optional.ofNullable(at);
    }

    /** @return the name of an XSLT element as this stylesheet writes it, such as {@code xsl:if} */
    public String instruction(String localName) {
        return xsltPrefix == null || xsltPrefix.isEmpty() ? localName : xsltPrefix + ":" + localName;
    }

    private static XsltBlock childAt(XsltBlock parent, int offset) {
        for (XsltBlock child : parent.children()) {
            if (child.range().contains(offset)) {
                return child;
            }
        }
        return null;
    }
}
