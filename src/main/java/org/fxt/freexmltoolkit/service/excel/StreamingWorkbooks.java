package org.fxt.freexmltoolkit.service.excel;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.ss.util.SheetUtil;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/**
 * Creates the streaming {@code .xlsx} workbooks of all exporters.
 * <p>
 * POI measures the width of a character with Java's font system whenever a streaming sheet is created. It
 * tolerates a font system that does not work ({@link NoClassDefFoundError}, {@link UnsatisfiedLinkError}) and
 * goes on with an estimate, but not the {@link ExceptionInInitializerError} the JVM throws the first time a
 * class cannot be initialised: the first export of a session failed on such a machine. The exporters set
 * their column widths themselves, so they do not need the measurement.
 */
public final class StreamingWorkbooks {

    private static final Logger logger = LogManager.getLogger(StreamingWorkbooks.class);

    private StreamingWorkbooks() {
    }

    /**
     * @param rowWindow the rows kept in memory; older ones go to a temporary file
     * @return a new workbook whose sheets can be created without a working font system; the caller closes it
     */
    public static SXSSFWorkbook create(int rowWindow) {
        SXSSFWorkbook workbook = new SXSSFWorkbook(rowWindow);
        absorbFirstFontFailure(() -> SheetUtil.getDefaultCharWidthAsFloat(workbook));
        return workbook;
    }

    /** Runs the measurement once, so that a class that cannot be initialised fails here and not in an export. */
    static void absorbFirstFontFailure(Runnable measurement) {
        try {
            measurement.run();
        } catch (ExceptionInInitializerError e) {
            logger.warn("Java's font system does not work, Excel exports go on without it", e);
        }
    }
}
