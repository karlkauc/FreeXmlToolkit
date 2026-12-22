package org.fxt.freexmltoolkit.service.xmldsig.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.SignatureService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Runs the W3C / interop XMLDSig test vectors shipped with Apache Santuario
 * ({@code src/test/resources/xmldsig/conformance/santuario}, see its README.md) through
 * {@link SignatureService#validateSignatureDetailed} and pins the outcome of every vector, as listed in
 * {@code santuario.tsv}. Verdict {@code OK}: the outcome is intended (a weak algorithm or key is refused);
 * {@code GAP}: a valid signature the service cannot check yet - when such a gap is closed, the vector's
 * expected status becomes {@code VALID}. No vector may end as {@code ERROR}: every one is a signature
 * property, never an application error.
 */
class XmlDsigConformanceTest {

    private static final String ROOT = "/xmldsig/conformance/santuario";

    /** One line of {@code santuario.tsv}. */
    record Vector(String file, SignatureService.ValidationStatus expected, String verdict, String note) {
        @Override
        public String toString() {
            return file;
        }
    }

    static Path root() {
        try {
            return Path.of(XmlDsigConformanceTest.class.getResource(ROOT).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    static List<Vector> vectors() throws IOException {
        List<Vector> vectors = new ArrayList<>();
        for (String line : Files.readAllLines(root().getParent().resolve("santuario.tsv"), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\t", -1);
            vectors.add(new Vector(parts[0], SignatureService.ValidationStatus.valueOf(parts[1]), parts[2], parts[3]));
        }
        return vectors;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("vectors")
    @DisplayName("Every vector ends with its pinned status")
    void vectorEndsWithItsPinnedStatus(Vector vector) {
        SignatureService.ValidationOutcome outcome = new SignatureService()
                .validateSignatureDetailed(root().resolve(vector.file()).toFile());
        assertEquals(vector.expected(), outcome.status(),
                vector.file() + " (" + vector.note() + "): " + outcome.message());
    }

    @Test
    @DisplayName("The manifest lists every signature vector, and no vector is pinned as an application error")
    void manifestIsComplete() throws IOException {
        Set<String> listed = new TreeSet<>();
        for (Vector vector : vectors()) {
            listed.add(vector.file());
            assertTrue(Set.of("OK", "GAP").contains(vector.verdict()), vector.file() + ": verdict " + vector.verdict());
            assertFalse(vector.expected() == SignatureService.ValidationStatus.ERROR, vector.file());
        }
        Set<String> onDisk = new TreeSet<>();
        try (Stream<Path> files = Files.walk(root())) {
            files.filter(p -> p.toString().endsWith(".xml"))
                    .forEach(p -> onDisk.add(root().relativize(p).toString().replace('\\', '/')));
        }
        assertEquals(onDisk, listed, "santuario.tsv and the vector files differ");
    }
}
