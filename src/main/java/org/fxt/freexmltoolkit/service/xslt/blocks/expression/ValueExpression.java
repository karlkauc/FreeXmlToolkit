package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.ArrayList;
import java.util.List;

import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Change;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Formula;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Pick;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.ReplaceEmpty;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Source;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionWriter.Piece;

/**
 * An expression as a chain of steps: where the value comes from and what is done with it, one after the other. Immutable.
 *
 * <p>A step that was read knows the text on both sides of its input and is written with it. So an expression that was not
 * changed is the same text again, and a change touches only the steps concerned.
 */
public final class ValueExpression {

    /**
     * @param before the text before the input; for the first step the whole text
     * @param input  the input it was read with
     */
    record Written(String before, String input, String after, int precedence) {
    }

    /** @param written how it was written, or {@code null} for a step that is new or changed */
    record Link(ExpressionStep step, Written written) {
    }

    private final String lead;
    private final List<Link> links;
    private final String trail;

    ValueExpression(String lead, List<Link> links, String trail) {
        this.lead = lead;
        this.links = List.copyOf(links);
        this.trail = trail;
    }

    /** Reads any text. What is no chain of steps, or no XPath, is one {@link Formula}. */
    public static ValueExpression read(String expression) {
        return ExpressionReader.read(expression);
    }

    /** @return a chain that only has its first step */
    public static ValueExpression of(Source source) {
        return new ValueExpression("", List.of(new Link(source, null)), "");
    }

    /** @return the steps in the order in which they work; never empty */
    public List<ExpressionStep> steps() {
        return links.stream().map(Link::step).toList();
    }

    /** @return whether a part is shown as it is, because the steps cannot show it */
    public boolean hasFormula() {
        return links.getFirst().step() instanceof Formula;
    }

    /** @return the expression */
    public String text() {
        return lead + pieces().getLast().text() + trail;
    }

    /** @return for every step the expression up to and with it, which gives the value shown under the step */
    public List<String> results() {
        return pieces().stream().map(Piece::text).toList();
    }

    /** @return with another source as its first step */
    public ValueExpression withSource(Source source) {
        List<Link> changed = new ArrayList<>(links);
        changed.set(0, new Link(source, null));
        return new ValueExpression(lead, changed, trail);
    }

    /** @param index of a step behind the first one */
    public ValueExpression with(int index, Change change) {
        checkChange(index, links.size() - 1);
        if (links.get(index).step().equals(change)) {
            return this;
        }
        List<Link> changed = new ArrayList<>(links);
        changed.set(index, new Link(change, null));
        return new ValueExpression(lead, changed, trail);
    }

    /** @param index where the step stands then, from 1 to the number of steps */
    public ValueExpression insert(int index, Change change) {
        checkChange(index, links.size());
        List<Link> changed = new ArrayList<>(links);
        changed.add(index, new Link(change, null));
        return new ValueExpression(lead, changed, trail);
    }

    /** @param index of a step behind the first one */
    public ValueExpression remove(int index) {
        checkChange(index, links.size() - 1);
        List<Link> changed = new ArrayList<>(links);
        changed.remove(index);
        return new ValueExpression(lead, changed, trail);
    }

    private static void checkChange(int index, int last) {
        if (index < 1 || index > last) {
            throw new IndexOutOfBoundsException("no step that changes the value: " + index);
        }
    }

    private List<Piece> pieces() {
        List<Piece> pieces = new ArrayList<>();
        for (Link link : links) {
            pieces.add(pieces.isEmpty() ? first(link) : next(link, pieces.getLast()));
        }
        return pieces;
    }

    private static Piece first(Link link) {
        return link.written() == null ? ExpressionWriter.source((Source) link.step())
                : new Piece(link.written().before(), link.written().precedence());
    }

    private static Piece next(Link link, Piece input) {
        Written written = link.written();
        boolean sameInput = written != null && written.input().equals(input.text());
        if (written == null || !sameInput && (link.step() instanceof ReplaceEmpty || link.step() instanceof Pick)) {
            // the input stands in it twice; whether "the first" needs brackets depends on the input
            return ExpressionWriter.change((Change) link.step(), input);
        }
        String text = sameInput ? input.text() : input.as(ExpressionReader.expected(link.step()));
        return new Piece(written.before() + text + written.after(), written.precedence());
    }

    @Override
    public String toString() {
        return text();
    }
}
