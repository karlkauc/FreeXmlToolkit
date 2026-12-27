package org.fxt.freexmltoolkit.service;

import java.io.FileNotFoundException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.ReadOnlyFileSystemException;
import java.util.Locale;

import javax.xml.stream.XMLStreamException;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.telemetry.QueryFailure;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;
import org.fxt.freexmltoolkit.service.telemetry.TelemetryEvent;
import org.xml.sax.SAXParseException;

/**
 * Turns any failure into words for the user: what happened and what to do. The one place that knows how a missing
 * file, a full disk, a refused connection, a document that is not well-formed, too little memory or an internal
 * error should be described - dialogs ({@code DialogHelper.showFailure}), panel status lines and the notice for
 * unexpected errors all use it, so the user never sees a bare {@code getMessage()} or a class name.
 *
 * <p>The texts name at most a file name, never the message of an internal exception. Network failures keep their
 * own detailed texts ({@link NetworkErrors}).
 */
public final class ErrorExplanations {

    /** What kind of failure it is. */
    public enum Kind {
        NETWORK, FILE_DENIED, FILE_MISSING, FILE_EXISTS, FILE_IN_USE, DISK_FULL, READ_ONLY, FILE_SYSTEM, ENCODING,
        NOT_WELL_FORMED, QUERY, OUT_OF_MEMORY, STACK_OVERFLOW, INTERNAL
    }

    /**
     * A failure in words.
     *
     * @param kind      the kind
     * @param what      one sentence: what happened
     * @param remedy    one sentence: what the user can do
     * @param detail    a message worth showing as it is (a parser's or processor's message with its position), or
     *                  null
     * @param userInput whether the user's input or environment caused it (not an error of the application)
     */
    public record Explanation(Kind kind, String what, String remedy, String detail, boolean userInput) {

        /** @return whether the application itself failed (an internal error, memory, recursion) */
        public boolean unexpected() {
            return kind == Kind.INTERNAL || kind == Kind.OUT_OF_MEMORY || kind == Kind.STACK_OVERFLOW;
        }

        /** @return what happened and, when there is one, the detail, as one text */
        public String whatWithDetail() {
            return detail == null || detail.isBlank() ? what : what + "\n" + detail;
        }
    }

    private ErrorExplanations() {
    }

    /**
     * @param error the failure (any cause chain); null gives an internal error
     * @return the explanation, never null
     */
    public static Explanation explain(Throwable error) {
        boolean userInput = error != null
                && QueryFailure.classify(error).status() == TelemetryEvent.Status.INVALID_INPUT;
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            Explanation found = explainOne(t, error, userInput);
            if (found != null) {
                return found;
            }
        }
        return internal(error);
    }

    private static Explanation explainOne(Throwable t, Throwable whole, boolean userInput) {
        if (t instanceof OutOfMemoryError) {
            long maxMb = Runtime.getRuntime().maxMemory() / (1024 * 1024);
            return new Explanation(Kind.OUT_OF_MEMORY, I18n.t("ErrorExplanations.oom.what", maxMb),
                    I18n.t("ErrorExplanations.oom.remedy"), null, false);
        }
        if (t instanceof StackOverflowError) {
            return new Explanation(Kind.STACK_OVERFLOW, I18n.t("ErrorExplanations.stack.what"),
                    I18n.t("ErrorExplanations.stack.remedy"), null, false);
        }
        if (NetworkErrors.classify(t) != NetworkErrors.Kind.OTHER) {
            return new Explanation(Kind.NETWORK, NetworkErrors.reason(whole), NetworkErrors.remedy(whole), null, true);
        }
        if (t instanceof SAXParseException sax) {
            return new Explanation(Kind.NOT_WELL_FORMED,
                    I18n.t("ErrorExplanations.xml.what", sax.getLineNumber(), sax.getColumnNumber()),
                    I18n.t("ErrorExplanations.xml.remedy"), sax.getMessage(), true);
        }
        if (t instanceof XMLStreamException xse && xse.getLocation() != null) {
            return new Explanation(Kind.NOT_WELL_FORMED,
                    I18n.t("ErrorExplanations.xml.what", xse.getLocation().getLineNumber(),
                            xse.getLocation().getColumnNumber()),
                    I18n.t("ErrorExplanations.xml.remedy"), stripLocation(xse.getMessage()), true);
        }
        if (t instanceof com.google.gson.JsonParseException) {
            return new Explanation(Kind.NOT_WELL_FORMED, I18n.t("ErrorExplanations.json.what"),
                    I18n.t("ErrorExplanations.json.remedy"), null, true);
        }
        if (t instanceof CharacterCodingException) {
            return new Explanation(Kind.ENCODING, I18n.t("ErrorExplanations.encoding.what"),
                    I18n.t("ErrorExplanations.encoding.remedy"), null, true);
        }
        Explanation file = explainFile(t);
        if (file != null) {
            return file;
        }
        QueryFailure query = QueryFailure.classify(t);
        if (query.errorCode() != null && isProcessorCode(query.errorCode())) {
            String hint = QueryErrorHints.hintFor(query.errorCode(), t.getMessage());
            return new Explanation(Kind.QUERY, I18n.t("ErrorExplanations.query.what", query.errorCode()),
                    hint != null ? hint : I18n.t("ErrorExplanations.query.remedy"), t.getMessage(), userInput);
        }
        return null;
    }

    private static Explanation explainFile(Throwable t) {
        if (t instanceof ReadOnlyFileSystemException) {
            return file(Kind.READ_ONLY, null);
        }
        if (t instanceof FileNotFoundException fnf) {
            String message = fnf.getMessage() == null ? "" : fnf.getMessage();
            // FileInputStream/FileOutputStream: "<path> (Access is denied)" / "(No such file or directory)"
            Kind kind = deniedText(message) ? Kind.FILE_DENIED : inUseText(message) ? Kind.FILE_IN_USE
                    : Kind.FILE_MISSING;
            int paren = message.lastIndexOf(" (");
            return file(kind, paren > 0 ? message.substring(0, paren) : null);
        }
        if (!(t instanceof FileSystemException fs)) {
            if (t instanceof java.io.IOException io && io.getMessage() != null && diskFullText(io.getMessage())) {
                return file(Kind.DISK_FULL, null);
            }
            return null;
        }
        String reason = fs.getReason() == null ? "" : fs.getReason();
        Kind kind;
        if (fs instanceof AccessDeniedException || deniedText(reason)) {
            kind = Kind.FILE_DENIED;
        } else if (fs instanceof NoSuchFileException || fs instanceof NotDirectoryException) {
            kind = Kind.FILE_MISSING;
        } else if (fs instanceof FileAlreadyExistsException) {
            kind = Kind.FILE_EXISTS;
        } else if (diskFullText(reason)) {
            kind = Kind.DISK_FULL;
        } else if (inUseText(reason)) {
            kind = Kind.FILE_IN_USE;
        } else if (reason.toLowerCase(Locale.ROOT).contains("read-only")) {
            kind = Kind.READ_ONLY;
        } else {
            kind = Kind.FILE_SYSTEM;
        }
        return file(kind, fs.getFile());
    }

    private static Explanation file(Kind kind, String path) {
        String name = fileName(path);
        String key = "ErrorExplanations." + kind.name().toLowerCase(Locale.ROOT).replace('_', '-');
        String what = name == null ? I18n.t(key + ".what-no-name") : I18n.t(key + ".what", name);
        return new Explanation(kind, what, I18n.t(key + ".remedy"), null, true);
    }

    private static Explanation internal(Throwable error) {
        String type = error == null ? "Error" : error.getClass().getSimpleName();
        boolean reported;
        try {
            reported = Telemetry.get().isErrorReportingEnabled();
        } catch (RuntimeException e) {
            reported = false;
        }
        return new Explanation(Kind.INTERNAL, I18n.t("ErrorExplanations.internal.what", type),
                I18n.t(reported ? "ErrorExplanations.internal.remedy-reported" : "ErrorExplanations.internal.remedy"),
                null, false);
    }

    /** @return the last part of a path (never the folders: they may name the user); Windows paths on any OS */
    static String fileName(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String p = path.strip();
        while (p.length() > 1 && (p.endsWith("/") || p.endsWith("\\"))) {
            p = p.substring(0, p.length() - 1);
        }
        int slash = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        return p.substring(slash + 1);
    }

    private static boolean deniedText(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        return t.contains("access is denied") || t.contains("permission denied") || t.contains("operation not permitted");
    }

    private static boolean inUseText(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        return t.contains("being used by another process") || t.contains("locked a portion of the file")
                || t.contains("resource busy");
    }

    private static boolean diskFullText(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        return t.contains("no space left") || t.contains("not enough space") || t.contains("disk quota exceeded")
                || t.contains("there is not enough space on the disk");
    }

    private static boolean isProcessorCode(String code) {
        return code.matches("[A-Z]{4}\\d{4}");
    }

    private static String stripLocation(String message) {
        if (message == null) {
            return null;
        }
        // "ParseError at [row,col]:[3,5]\nMessage: ..." -> the message
        int i = message.indexOf("Message: ");
        return i >= 0 ? message.substring(i + "Message: ".length()).strip() : message;
    }
}
