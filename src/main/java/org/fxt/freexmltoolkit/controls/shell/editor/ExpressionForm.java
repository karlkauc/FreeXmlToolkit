package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.List;

import javafx.scene.Node;

import org.fxt.freexmltoolkit.service.xslt.blocks.values.StepValues;

/** A way to show an expression in the expression builder so that it can be built without typing it. */
interface ExpressionForm {

    Node node();

    void show(String expression);

    /** Puts the keyboard where building starts. */
    void focusStart();

    String text();

    /** @return the expressions whose values are wanted; the last one is the result */
    List<String> probes();

    /** @return what the person calls the place of a probe */
    String nameOf(int probe);

    /** @return the title of the column with the values of the first probe */
    String sourceTitle();

    /**
     * Shows what the probes gave.
     *
     * @param now  one for every probe that was run in the pass looked at
     * @param most the most items of every probe in any pass
     */
    void showValues(List<StepValues.StepValue> now, List<Integer> most);
}
