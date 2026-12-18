package org.fxt.freexmltoolkit.util;

import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.security.CodeSource;

/**
 * Where a class was loaded from (the application JAR, or a classes folder in development).
 *
 * <p>Use this, not {@code getProtectionDomain().getCodeSource().getLocation()}: classes that come from
 * the startup cache ({@code fxt.aot}, JDK AOT cache) have a code source without a location, so that
 * call returned {@code null} in every packaged start with the cache (the external log4j2.xml, the
 * installation folder of the updater). The class file's own resource URL still names its JAR.</p>
 */
public final class CodeLocation {

    private CodeLocation() {
    }

    /**
     * @param type a class of the application
     * @return the JAR or classes folder {@code type} was loaded from, or {@code null} when unknown
     */
    public static Path of(Class<?> type) {
        try {
            CodeSource source = type.getProtectionDomain().getCodeSource();
            if (source != null && source.getLocation() != null) {
                return Path.of(source.getLocation().toURI());
            }
        } catch (Exception | LinkageError e) { // NOPMD - fall back to the resource URL
            // the resource URL below
        }
        return fromResource(type.getResource(type.getSimpleName() + ".class"), type.getName());
    }

    /**
     * @param classFile the URL of the class file ({@code jar:file:/…/x.jar!/a/B.class} or {@code file:/…/a/B.class})
     * @param className the class's binary name
     * @return the JAR, or the classes folder, holding the class file; {@code null} when not derivable
     */
    static Path fromResource(URL classFile, String className) {
        if (classFile == null) {
            return null;
        }
        try {
            if ("jar".equals(classFile.getProtocol())) {
                String spec = classFile.toString();
                int separator = spec.indexOf("!/");
                return separator < 0 ? null : Path.of(new URI(spec.substring("jar:".length(), separator)));
            }
            if ("file".equals(classFile.getProtocol())) {
                Path path = Path.of(classFile.toURI());
                for (int i = 0; i < className.split("\\.").length && path != null; i++) {
                    path = path.getParent();
                }
                return path;
            }
        } catch (Exception e) { // NOPMD - unknown layout
            return null;
        }
        return null;
    }
}
