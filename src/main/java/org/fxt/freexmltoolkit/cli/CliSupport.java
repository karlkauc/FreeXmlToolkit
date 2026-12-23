package org.fxt.freexmltoolkit.cli;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.controls.shell.editor.search.EncodingSniffer;
import org.fxt.freexmltoolkit.di.ServiceRegistry;

import picocli.CommandLine;

/** Shared helpers of the subcommands: service setup, input files, output. */
final class CliSupport {

    private static volatile boolean initialized;

    private CliSupport() {
    }

    /**
     * Prepares the services the way the application does, minus everything interactive: the
     * proxy from the settings applies to schema downloads, telemetry stays off.
     */
    static synchronized void initServices() {
        if (initialized) {
            return;
        }
        if (System.getProperty("java.net.useSystemProxies") == null) {
            System.setProperty("java.net.useSystemProxies", "true");
        }
        ServiceRegistry.initialize();
        org.fxt.freexmltoolkit.plugin.PluginManager.getInstance().loadAll(); // their validators
        try {
            org.fxt.freexmltoolkit.service.ConnectionServiceImpl.getInstance().applyGlobalSettings();
        } catch (RuntimeException e) {
            org.apache.logging.log4j.LogManager.getLogger(CliSupport.class)
                    .warn("Could not apply the proxy settings: {}", e.toString());
        }
        initialized = true;
    }

    /**
     * Expands the given files and folders: files are taken as they are, folders are searched
     * recursively for file names matching one of the globs (hidden folders are skipped).
     *
     * @throws CommandLine.ParameterException when an input does not exist (exit code 2)
     */
    static List<Path> expand(CommandLine commandLine, List<Path> inputs, List<String> globs) {
        List<PathMatcher> matchers = new ArrayList<>();
        for (String glob : globs) {
            matchers.add(FileSystems.getDefault().getPathMatcher("glob:" + glob.trim()));
        }
        Set<Path> files = new LinkedHashSet<>();
        for (Path input : inputs) {
            if (Files.isRegularFile(input)) {
                files.add(input);
            } else if (Files.isDirectory(input)) {
                try (Stream<Path> walk = Files.walk(input)) {
                    walk.filter(Files::isRegularFile)
                            .filter(p -> !insideHiddenFolder(input, p))
                            .filter(p -> matchers.stream().anyMatch(m -> m.matches(p.getFileName())))
                            .sorted()
                            .forEach(files::add);
                } catch (IOException e) {
                    throw new UncheckedIOException("Cannot read the folder " + input + ": " + e.getMessage(), e);
                }
            } else {
                throw new CommandLine.ParameterException(commandLine, "File not found: " + input);
            }
        }
        return new ArrayList<>(files);
    }

    private static boolean insideHiddenFolder(Path root, Path file) {
        Path relative = root.relativize(file).getParent();
        if (relative == null) {
            return false;
        }
        for (Path part : relative) {
            if (part.toString().startsWith(".")) {
                return true;
            }
        }
        return false;
    }

    /** @throws CommandLine.ParameterException when {@code file} is given but is not a file */
    /**
     * Parses a {@code --*-version} option value of a standard; an unknown value is a usage error listing the
     * accepted values.
     */
    static <E extends Enum<E> & org.fxt.freexmltoolkit.service.standards.StandardVersion> E version(
            CommandLine commandLine, Class<E> type, String value, String what) {
        E parsed = org.fxt.freexmltoolkit.service.standards.StandardVersion.parseStrict(type, value);
        if (parsed == null) {
            throw new CommandLine.ParameterException(commandLine, "Unknown " + what + " version '" + value
                    + "' (use " + org.fxt.freexmltoolkit.service.standards.StandardVersion.acceptedValues(type) + ")");
        }
        return parsed;
    }

    static void requireFile(CommandLine commandLine, Path file, String what) {
        if (file != null && !Files.isRegularFile(file)) {
            throw new CommandLine.ParameterException(commandLine, what + " not found: " + file);
        }
        org.fxt.freexmltoolkit.util.LocalUris.trustHostOf(file);
    }

    /**
     * Reads a text file in the encoding it declares: byte order mark, then the {@code encoding} of an XML
     * declaration, else UTF-8; bytes that are not valid there although nothing declared them are read as
     * windows-1252 / ISO-8859-1 ({@link EncodingSniffer}). A BOM is not part of the text.
     */
    static String read(Path file) throws IOException {
        return EncodingSniffer.load(file).text();
    }

    /** Decodes bytes (e.g. standard input) the way {@link #read(Path)} decodes a file. */
    static String decode(byte[] bytes) {
        return EncodingSniffer.decode(bytes).text();
    }

    /**
     * Writes text in the encoding its XML declaration names (UTF-16 with a byte order mark), else as UTF-8,
     * creating missing parent folders. A merged or transformed document that declares
     * {@code encoding="ISO-8859-1"} is thus written in ISO-8859-1, not as UTF-8 that contradicts its declaration.
     *
     * @throws IOException also when the text has characters the declared encoding cannot represent
     */
    static void write(Path file, String text) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Charset charset = EncodingSniffer.declaredEncoding(text);
        if (charset == null) {
            charset = StandardCharsets.UTF_8;
        }
        if (!charset.newEncoder().canEncode(text)) {
            throw new IOException("the text has characters that cannot be written in " + charset.name()
                    + ", the encoding its XML declaration names; change the declaration (e.g. to UTF-8)");
        }
        Files.writeString(file, text, charset);
    }

    /** The file name without its extension. */
    static String baseName(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** The lower-case extension without the dot, or an empty string. */
    static String extension(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT) : "";
    }
}
