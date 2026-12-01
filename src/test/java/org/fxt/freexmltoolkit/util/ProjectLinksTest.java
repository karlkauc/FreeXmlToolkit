package org.fxt.freexmltoolkit.util;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Sanity checks for the central project link constants. */
class ProjectLinksTest {

    @Test
    void allLinksAreAbsoluteHttpsUrls() {
        for (String url : List.of(ProjectLinks.WEBSITE_URL, ProjectLinks.GITHUB_URL, ProjectLinks.DOCS_URL,
                ProjectLinks.ISSUES_URL, ProjectLinks.SPONSORS_URL)) {
            URI uri = URI.create(url);
            assertEquals("https", uri.getScheme(), url);
            assertNotNull(uri.getHost(), url);
        }
    }

    @Test
    void websiteAndDocumentationUseTheMainAddress() {
        // www is the main address; the name without www only redirects there
        assertEquals("https://www.freexmltoolkit.org", ProjectLinks.WEBSITE_URL);
        assertTrue(ProjectLinks.DOCS_URL.startsWith("https://www.freexmltoolkit.org/"), ProjectLinks.DOCS_URL);
    }

    @Test
    void contactAddressIsTheProjectMailbox() {
        assertEquals("office@freexmltoolkit.org", ProjectLinks.CONTACT_EMAIL);
        assertEquals("mailto", URI.create("mailto:" + ProjectLinks.CONTACT_EMAIL).getScheme());
    }

    @Test
    void sponsorsLinkPointsToGitHubSponsors() {
        assertEquals("https://github.com/sponsors/karlkauc", ProjectLinks.SPONSORS_URL);
    }
}
