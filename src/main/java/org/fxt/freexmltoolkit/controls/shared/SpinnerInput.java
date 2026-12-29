package org.fxt.freexmltoolkit.controls.shared;

import java.util.Objects;

import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.util.StringConverter;

/**
 * Makes an editable number spinner keep its value when the typed text is no number. JavaFX turns an
 * empty field into the value {@code null} and throws for letters, so every listener and every
 * {@code int x = spinner.getValue()} would have to expect both. With this the last value stays and the
 * field shows it again. {@code FxmlViews} installs it on every spinner of a layout.
 */
public final class SpinnerInput {

    private SpinnerInput() {
    }

    /** Guards {@code spinner}, also when it gets its value factory later. Only number spinners are changed. */
    public static <T> void keepValueOnInvalidText(Spinner<T> spinner) {
        install(spinner, false);
    }

    /** Like {@link #keepValueOnInvalidText}, but an emptied field still means "no value" ({@code null}). */
    public static <T> void keepValueOnLetters(Spinner<T> spinner) {
        install(spinner, true);
    }

    private static <T> void install(Spinner<T> spinner, boolean emptyAllowed) {
        guard(spinner, spinner.getValueFactory(), emptyAllowed);
        spinner.valueFactoryProperty().addListener((obs, old, factory) -> guard(spinner, factory, emptyAllowed));
    }

    private static <T> void guard(Spinner<T> spinner, SpinnerValueFactory<T> factory, boolean emptyAllowed) {
        boolean numbers = factory instanceof SpinnerValueFactory.IntegerSpinnerValueFactory
                || factory instanceof SpinnerValueFactory.DoubleSpinnerValueFactory;
        if (numbers && !(factory.getConverter() instanceof KeepingConverter<T>)) {
            factory.setConverter(new KeepingConverter<>(spinner, factory, factory.getConverter(), emptyAllowed));
        }
    }

    /** Reads like the original converter, but answers with the current value for text it cannot read. */
    private static final class KeepingConverter<T> extends StringConverter<T> {
        private final Spinner<T> spinner;
        private final SpinnerValueFactory<T> factory;
        private final StringConverter<T> original;
        private final boolean emptyAllowed;

        KeepingConverter(Spinner<T> spinner, SpinnerValueFactory<T> factory, StringConverter<T> original,
                         boolean emptyAllowed) {
            this.spinner = spinner;
            this.factory = factory;
            this.original = Objects.requireNonNull(original);
            this.emptyAllowed = emptyAllowed;
        }

        @Override
        public String toString(T value) {
            return original.toString(value);
        }

        @Override
        public T fromString(String text) {
            T value = read(text);
            if (value != null || emptyAllowed && (text == null || text.isBlank())) {
                return value;
            }
            // The value does not change, so the spinner would leave the unreadable text in the field
            T current = factory.getValue();
            spinner.getEditor().setText(original.toString(current));
            return current;
        }

        private T read(String text) {
            try {
                return original.fromString(text);
            } catch (RuntimeException notANumber) { // NumberFormatException, or a wrapped ParseException
                return null;
            }
        }
    }
}
