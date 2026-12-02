package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;

import org.junit.jupiter.api.Test;

/** {@link SchemaUrls#normalize}: remote schema locations become valid URIs, everything else stays. */
class SchemaUrlsTest {

    @Test
    void escapesCharactersThatAreNotAllowedInAUri() {
        assertEquals("http://example.com/my%20schemas/a.xsd", SchemaUrls.normalize("http://example.com/my schemas/a.xsd"));
        assertEquals("https://example.com/a%7Cb.xsd", SchemaUrls.normalize("https://example.com/a|b.xsd"));
        assertEquals("https://example.com/%C3%A4.xsd", SchemaUrls.normalize("https://example.com/ä.xsd"));
        // trimmed like an attribute value with stray blanks
        assertEquals("https://example.com/a.xsd", SchemaUrls.normalize("  https://example.com/a.xsd "));
        assertDoesNotThrow(() -> URI.create(SchemaUrls.normalize("http://example.com/a b{c}.xsd")));
    }

    @Test
    void keepsWhatIsAlreadyValid() {
        String valid = "https://example.com/path/a%20b.xsd?x=1&y=2#frag";
        assertEquals(valid, SchemaUrls.normalize(valid));
        assertEquals("https://example.com/100%25.xsd", SchemaUrls.normalize("https://example.com/100%.xsd"));
    }

    @Test
    void leavesOtherLocationsAlone() {
        assertNull(SchemaUrls.normalize(null));
        assertEquals("my schemas/a.xsd", SchemaUrls.normalize("my schemas/a.xsd"));
        assertEquals("file:///C:/my schemas/a.xsd", SchemaUrls.normalize("file:///C:/my schemas/a.xsd"));
        assertEquals("C:\\schemas\\a b.xsd", SchemaUrls.normalize("C:\\schemas\\a b.xsd"));
    }
}
