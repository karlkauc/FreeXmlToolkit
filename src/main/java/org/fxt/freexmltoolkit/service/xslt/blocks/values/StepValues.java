package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import java.util.List;

import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Status;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Tally;

/**
 * What the expressions of an expression builder gave at the place of a block: one row for every time the run came by. The
 * values are document content: they are neither logged nor written anywhere.
 *
 * @param status   how the run ended
 * @param message  why it ended early; empty after a complete one
 * @param usable   how many of the expressions were run. The one behind them does not compile, and what builds on it was left
 *                 out
 * @param mistake  what is wrong with the first expression that was not run, or empty
 * @param rows     the first {@link #MAX_ROWS}
 * @param results  one for every expression that was run
 */
public record StepValues(Status status, String message, int usable, String mistake, List<Row> rows, List<Result> results) {

    /** Passes that are shown. */
    public static final int MAX_ROWS = 200;

    /**
     * One time the run came by.
     *
     * @param name     the first value of the pass, by which a person knows it, or empty
     * @param position in the loop, or how often the template was entered, from 1
     * @param values   one for every expression that was run
     */
    public record Row(String name, int position, List<StepValue> values) {
    }

    /**
     * @param items the number of items
     * @param text  their text, cut after 200 characters
     * @param error why there is no value, or {@code null}
     */
    public record StepValue(int items, String text, String error) {

        /** @return whether a calculation had no number to work with */
        public boolean isNotANumber() {
            return error == null && items == 1 && text.equals("NaN");
        }
    }

    /**
     * An expression over all passes, also those that have no row.
     *
     * @param tally  the passes with a value
     * @param failed the passes with an error
     */
    public record Result(Tally tally, int failed) {
    }

    public StepValues {
        rows = List.copyOf(rows);
        results = List.copyOf(results);
    }
}
