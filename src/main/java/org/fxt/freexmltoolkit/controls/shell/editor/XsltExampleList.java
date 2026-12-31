package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * The example values of the selected block of a stylesheet, for the Inspector.
 *
 * @param values  one per pass of the loop around the block, or its only one
 * @param current the pass looked at, from 0
 * @param passes  how many passes there were; more than {@code values} when not all are kept
 * @param choose  looks at another pass
 */
public record XsltExampleList(List<String> values, int current, int passes, IntConsumer choose) {
}
