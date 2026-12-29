package org.fxt.freexmltoolkit.controls.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;

import javafx.event.ActionEvent;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.util.WaitForAsyncUtils;

/** A number field that is emptied or holds letters keeps its value. */
@ExtendWith(ApplicationExtension.class)
class SpinnerInputTest {

    @Test
    void unreadableTextKeepsTheValue() {
        onFx(() -> {
            Spinner<Integer> spinner = editable(new SpinnerValueFactory.IntegerSpinnerValueFactory(0, 99, 7));
            SpinnerInput.keepValueOnInvalidText(spinner);
            for (String typed : new String[] {"", "  ", "abc", "1.5", "99999999999"}) {
                spinner.getEditor().setText(typed);
                spinner.getEditor().fireEvent(new ActionEvent()); // Enter
                assertEquals(7, spinner.getValue(), "after '" + typed + "'");
                assertEquals("7", spinner.getEditor().getText(), "after '" + typed + "'");
            }
        });
    }

    @Test
    void numbersAreStillTakenAndLimited() {
        onFx(() -> {
            Spinner<Integer> spinner = editable(new SpinnerValueFactory.IntegerSpinnerValueFactory(0, 99, 7));
            SpinnerInput.keepValueOnInvalidText(spinner);
            spinner.getEditor().setText("12");
            spinner.commitValue();
            assertEquals(12, spinner.getValue());
            spinner.getEditor().setText("500");
            spinner.commitValue();
            assertEquals(99, spinner.getValue());
        });
    }

    @Test
    void aValueFactorySetLaterIsGuardedToo() {
        onFx(() -> {
            Spinner<Double> spinner = new Spinner<>();
            spinner.setEditable(true);
            SpinnerInput.keepValueOnInvalidText(spinner);
            spinner.setValueFactory(new SpinnerValueFactory.DoubleSpinnerValueFactory(1, 3, 2));
            for (String typed : new String[] {"", "wide"}) {
                spinner.getEditor().setText(typed);
                spinner.commitValue();
                assertEquals(2.0, spinner.getValue(), "after '" + typed + "'");
            }
        });
    }

    private static <T> Spinner<T> editable(SpinnerValueFactory<T> factory) {
        Spinner<T> spinner = new Spinner<>(factory);
        spinner.setEditable(true);
        return spinner;
    }

    private static void onFx(Runnable check) {
        WaitForAsyncUtils.waitForAsyncFx(5000, check);
    }
}
