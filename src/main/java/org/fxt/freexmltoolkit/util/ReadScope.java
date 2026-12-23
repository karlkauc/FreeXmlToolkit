package org.fxt.freexmltoolkit.util;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * The folders a schema or grammar may be read from while something runs on this thread, for callers that promise to
 * stay inside given folders (the tools of the MCP server). Without a scope everything the user can read is allowed.
 * Files the user registered (Schema Library, XML catalogs) and downloaded schemas are not subject to it: the resolvers
 * ask only for locations a document or schema names itself.
 */
public final class ReadScope {

    private static final ThreadLocal<Scope> SCOPE = new ThreadLocal<>();

    private record Scope(List<Path> roots, Runnable onRefused) {
    }

    private ReadScope() {
    }

    /** What runs in a scope. */
    @FunctionalInterface
    public interface Action<T> {
        T run();
    }

    /** Runs {@code action} with reads limited to {@code realRoots} (real paths). */
    public static <T> T within(List<Path> realRoots, Action<T> action) {
        return within(realRoots, () -> { }, action);
    }

    /** As {@link #within(List, Action)}; {@code onRefused} runs whenever a file is refused. */
    public static <T> T within(List<Path> realRoots, Runnable onRefused, Action<T> action) {
        Scope before = SCOPE.get();
        SCOPE.set(new Scope(List.copyOf(realRoots), onRefused));
        try {
            return action.run();
        } finally {
            if (before == null) {
                SCOPE.remove();
            } else {
                SCOPE.set(before);
            }
        }
    }

    /** @return whether {@code file} may be read here */
    public static boolean allows(Path file) {
        Scope scope = SCOPE.get();
        if (scope == null || file != null && RootedPaths.within(file, scope.roots()).isPresent()) {
            return true;
        }
        scope.onRefused().run();
        return false;
    }

    /** @return whether reads are limited here */
    public static boolean isActive() {
        return SCOPE.get() != null;
    }

    /** @throws IOException when {@code file} is outside the scope; the message does not tell whether it exists */
    public static void require(Path file) throws IOException {
        if (!allows(file)) {
            throw new IOException("Outside the allowed folders: " + file.getFileName());
        }
    }
}
