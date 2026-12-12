package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;

import javafx.geometry.Insets;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.util.Duration;

/**
 * The scroll bar of the Large File Viewer's text over the <em>whole</em> file: the list shows at most
 * a window of rows (a file can have billions), this rail stands for all of them. The thumb shows
 * where the visible rows are; pressing or dragging moves there. Marks show search hits, problems and
 * bookmarks, drawn per pixel row so thousands of marks stay a few nodes. Everything is styled by CSS
 * ({@code fxt-lf-rail*}).
 */
final class LargeFileScrollRail extends Region {

    /** The kinds of marks, each with its own style class. */
    enum Mark {
        HIT("fxt-lf-rail-hit"),
        PROBLEM("fxt-lf-rail-problem"),
        BOOKMARK("fxt-lf-rail-bookmark");

        final String styleClass;

        Mark(String styleClass) {
            this.styleClass = styleClass;
        }
    }

    private static final double MIN_THUMB = 16;

    private final Region thumb = new Region();
    private final MarksLayer marksLayer = new MarksLayer();
    private final Map<Mark, double[]> marks = new EnumMap<>(Mark.class);
    private final Tooltip tooltip = new Tooltip();
    private long total;
    private long top;
    private long visible = 1;
    private LongConsumer onSeek = row -> { };
    private LongFunction<String> describe = row -> null;
    private double dragOffset = -1;
    /** the size the marks were laid out for; NaN = lay them out again */
    private double marksHeight = Double.NaN;
    private double marksWidth = Double.NaN;

    LargeFileScrollRail() {
        getStyleClass().add("fxt-lf-rail");
        setId("large-file-rail");
        thumb.getStyleClass().add("fxt-lf-rail-thumb");
        thumb.setManaged(false);
        marksLayer.setManaged(false);
        marksLayer.setMouseTransparent(true);
        getChildren().addAll(thumb, marksLayer);
        setMinWidth(16);
        setPrefWidth(16);
        setMaxWidth(16);
        setPadding(new Insets(2, 2, 2, 2));
        tooltip.setShowDelay(Duration.millis(150));
        Tooltip.install(this, tooltip);
        addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
        addEventHandler(MouseEvent.MOUSE_DRAGGED, this::dragged);
        addEventHandler(MouseEvent.MOUSE_RELEASED, e -> dragOffset = -1);
        addEventHandler(MouseEvent.MOUSE_MOVED, e -> tooltip.setText(text(rowAt(e.getY()))));
    }

    /** Called with the row to show at the top when the rail is pressed or dragged. */
    void setOnSeek(LongConsumer onSeek) {
        this.onSeek = onSeek;
    }

    /** Describes a row for the tooltip (e.g. "Line 1,234,567"). */
    void setDescriber(LongFunction<String> describe) {
        this.describe = describe;
    }

    /**
     * @param total   all rows of the file
     * @param top     the first visible row
     * @param visible the number of visible rows
     */
    void setPosition(long total, long top, long visible) {
        if (total == this.total && top == this.top && visible == this.visible) {
            return;
        }
        this.total = Math.max(0, total);
        this.top = Math.max(0, top);
        this.visible = Math.max(1, visible);
        requestLayout();
    }

    /** @param fractions where the marks are, each 0..1 of the file ({@code null} or empty = none) */
    void setMarks(Mark kind, double[] fractions) {
        if (fractions == null || fractions.length == 0) {
            marks.remove(kind);
        } else {
            marks.put(kind, fractions.clone());
        }
        marksHeight = Double.NaN;
        requestLayout();
    }

    /** @return the marks of a kind (tests) */
    double[] marks(Mark kind) {
        return marks.getOrDefault(kind, new double[0]);
    }

    /** @return the thumb's top as a fraction of the track (tests) */
    double thumbFraction() {
        return total <= 0 ? 0 : (double) top / total;
    }

    private String text(long row) {
        String text = describe.apply(row);
        return text == null ? "" : text;
    }

    private double trackTop() {
        return snappedTopInset();
    }

    private double trackHeight() {
        return Math.max(1, getHeight() - snappedTopInset() - snappedBottomInset());
    }

    private double thumbHeight() {
        if (total <= 0) {
            return trackHeight();
        }
        return Math.min(trackHeight(), Math.max(MIN_THUMB, trackHeight() * visible / total));
    }

    private long rowAt(double y) {
        if (total <= 0) {
            return 0;
        }
        double fraction = (y - trackTop()) / trackHeight();
        return Math.max(0, Math.min(total - 1, (long) (Math.max(0, Math.min(1, fraction)) * total)));
    }

    private void pressed(MouseEvent e) {
        double thumbY = thumb.getLayoutY();
        if (e.getY() >= thumbY && e.getY() <= thumbY + thumb.getHeight()) {
            dragOffset = e.getY() - thumbY;
        } else {
            dragOffset = thumbHeight() / 2;
            seekTo(e.getY());
        }
        e.consume();
    }

    private void dragged(MouseEvent e) {
        if (dragOffset >= 0) {
            seekTo(e.getY());
        }
        e.consume();
    }

    /** Moves so that the thumb's top is at {@code y - dragOffset}. */
    private void seekTo(double y) {
        if (total <= 0) {
            return;
        }
        double free = Math.max(1, trackHeight() - thumbHeight());
        double fraction = Math.max(0, Math.min(1, (y - dragOffset - trackTop()) / free));
        long row = (long) (fraction * Math.max(0, total - visible));
        onSeek.accept(row);
    }

    @Override
    protected void layoutChildren() {
        double width = getWidth() - snappedLeftInset() - snappedRightInset();
        double free = Math.max(0, trackHeight() - thumbHeight());
        double fraction = total <= visible ? 0 : Math.min(1, (double) top / (total - visible));
        thumb.resizeRelocate(snappedLeftInset(), trackTop() + free * fraction, width, thumbHeight());
        marksLayer.resizeRelocate(0, 0, getWidth(), getHeight());
        if (trackHeight() != marksHeight || width != marksWidth) {
            marksHeight = trackHeight();
            marksWidth = width;
            layoutMarks(width);
        }
    }

    /** One small region per run of marked pixel rows and kind. */
    private void layoutMarks(double width) {
        int height = (int) Math.ceil(trackHeight());
        List<Region> nodes = new ArrayList<>();
        for (Map.Entry<Mark, double[]> entry : marks.entrySet()) {
            BitSet pixels = new BitSet(height + 1);
            for (double fraction : entry.getValue()) {
                pixels.set((int) Math.max(0, Math.min(height - 1, fraction * height)));
            }
            for (int y = pixels.nextSetBit(0); y >= 0; ) {
                int end = pixels.nextClearBit(y);
                Region mark = new Region();
                mark.getStyleClass().addAll("fxt-lf-rail-mark", entry.getKey().styleClass);
                mark.setManaged(false);
                double markWidth = Math.max(3, width / 2);
                mark.resizeRelocate(snappedLeftInset() + width - markWidth, trackTop() + y, markWidth, Math.max(2, end - y));
                nodes.add(mark);
                y = pixels.nextSetBit(end);
            }
        }
        marksLayer.set(nodes);
    }

    /** A region whose children the rail sets. */
    private static final class MarksLayer extends Region {
        void set(List<Region> nodes) {
            getChildren().setAll(nodes);
        }
    }
}
