package org.fxt.freexmltoolkit.service;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import org.fxt.freexmltoolkit.util.LocalUris;

import net.sf.saxon.Configuration;

/**
 * Blocks network access from XPath, XQuery and XSLT evaluated with Saxon: {@code doc()},
 * {@code document()}, {@code unparsed-text()}, {@code unparsed-text-lines()} and {@code collection()}
 * read only what {@link org.fxt.freexmltoolkit.util.LocalUris} calls local (URIs the Schema Library or a
 * catalog maps to a local file excepted); local references resolve as usual. Every Saxon processor that evaluates expressions or stylesheets from documents
 * or the user goes through {@link #restrict(Configuration)}: the transformation engine, the Query
 * Console's XPath mode, grid formulas and filters (an expression saved in a document must not make
 * the application fetch a URL, see docs/administer/threat-model.md).
 */
public final class SaxonResourceAccess {

    private static final Logger logger = LogManager.getLogger(SaxonResourceAccess.class);

    private SaxonResourceAccess() {
    }

    /**
     * The XML parser Saxon reads documents with (input of XPath, XQuery, XSLT, grid formulas,
     * Schematron) gets the settings of every other parser in the application: secure processing
     * (bounded entity expansion: a "billion laughs" document ran Saxon out of memory after two
     * minutes) and no external entities or DTDs (XXE: a document could read local files).
     */
    static void secureSourceParser(Configuration config) {
        setParserFeature(config, javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
        setParserFeature(config, "http://xml.org/sax/features/external-general-entities", false);
        setParserFeature(config, "http://xml.org/sax/features/external-parameter-entities", false);
        setParserFeature(config, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
    }

    private static void setParserFeature(Configuration config, String feature, boolean value) {
        try {
            config.setConfigurationProperty(net.sf.saxon.lib.FeatureKeys.XML_PARSER_FEATURE
                    + java.net.URLEncoder.encode(feature, java.nio.charset.StandardCharsets.UTF_8), value);
        } catch (RuntimeException e) {
            logger.warn("Could not set XML parser feature {} for Saxon: {}", feature, e.getMessage());
        }
    }

    /** @return a new Saxon-HE processor whose configuration is {@linkplain #restrict restricted} */
    public static net.sf.saxon.s9api.Processor restrictedProcessor() {
        net.sf.saxon.s9api.Processor processor = new net.sf.saxon.s9api.Processor(false);
        restrict(processor.getUnderlyingConfiguration());
        return processor;
    }

    /**
     * Installs resolvers that block network access from doc()/document() and unparsed-text().
     *
     * <p>For doc()/document(), the Schema Library's user entries and registered catalogs are
     * consulted first: a mapped URI is served from its local target regardless of scheme. Any
     * remaining reference over http/https/ftp is rejected; local (file / relative) references
     * fall through to Saxon's default resolution. This blocks SSRF and remote exfiltration
     * without preventing legitimate local data access.
     *
     * @param config the Saxon configuration to harden
     */
    public static void restrict(Configuration config) {
        secureSourceParser(config);
        try {
            // doc() / document() (and other resource lookups) go through the ResourceResolver in
            // Saxon 12. Capture the existing (default) resolver, then install a wrapper that blocks
            // remote references and delegates everything local to the default.
            final net.sf.saxon.lib.ResourceResolver defaultResolver = config.getResourceResolver();
            config.setResourceResolver(request -> {
                if (request != null && request.uri != null) {
                    // Schema Library / catalogs first: a mapped URI is served from its local
                    // target (or its cached copy; an uncached remote entry is only downloaded
                    // when SchemaLibraryLookup's offline rule allows it).
                    var library = org.fxt.freexmltoolkit.service.SchemaLibraryServiceImpl.shared();
                    java.nio.file.Path mapped = org.fxt.freexmltoolkit.service.SchemaLibraryLookup
                            .localFileFor(library, null, request.uri, request.baseUri,
                                    library.isRemoteDownloadAllowed())
                            .orElse(null);
                    if (mapped != null) {
                        return new javax.xml.transform.stream.StreamSource(mapped.toFile());
                    }
                }
                if (request != null && !isLocalRequest(request)) {
                    throw new net.sf.saxon.trans.XPathException(
                            "Blocked remote resource reference (doc()/document()): " + request.uri);
                }
                // Local / relative reference: delegate to the default resolver (null = Saxon default).
                return defaultResolver != null ? defaultResolver.resolve(request) : null;
            });

            // unparsed-text() / unparsed-text-lines(): block remote, delegate local to Saxon's
            // standard resolver so encoding handling is preserved.
            final net.sf.saxon.lib.UnparsedTextURIResolver standardUnparsedText =
                    new net.sf.saxon.lib.StandardUnparsedTextResolver();
            config.setUnparsedTextURIResolver((absoluteURI, encoding, cfg) -> {
                if (absoluteURI != null && !LocalUris.isLocal(absoluteURI)) {
                    throw new net.sf.saxon.trans.XPathException(
                            "Blocked remote resource reference in unparsed-text(): " + absoluteURI);
                }
                return standardUnparsedText.resolve(absoluteURI, encoding, cfg);
            });

            // collection() / uri-collection(): the collection and every member a catalog file lists
            config.setCollectionFinder(guardCollections(config.getCollectionFinder(), LocalUris::isLocal,
                    uri -> new net.sf.saxon.trans.XPathException("Blocked remote resource reference in collection(): " + uri)));

            logger.debug("SECURITY: network resource access (doc(), unparsed-text()) is blocked");
        } catch (Exception e) {
            logger.warn("Could not install restrictive resource resolvers: {}", e.getMessage());
        }
    }

    /** Text of the error for a read refused by {@link #selfContained}. */
    static final String NOT_READ = "Other files are not read here";

    /** @return a new processor whose expressions see nothing but their own document ({@link #selfContained}) */
    public static net.sf.saxon.s9api.Processor selfContainedProcessor() {
        net.sf.saxon.s9api.Processor processor = new net.sf.saxon.s9api.Processor(false);
        selfContained(processor.getUnderlyingConfiguration());
        return processor;
    }

    /**
     * For code that runs although nobody started it - a formula saved in a document that is shown, the static
     * expressions of a stylesheet or pipeline that is only checked while it is open: no other file, no
     * collection and no environment variable can be read. Modules ({@code xsl:include}, {@code xsl:import}) still
     * load from local files.
     */
    public static void selfContained(Configuration config) {
        restrict(config);
        net.sf.saxon.lib.ResourceResolver restricted = config.getResourceResolver();
        config.setResourceResolver(request -> {
            if (request != null && net.sf.saxon.lib.ResourceRequest.XSLT_NATURE.equals(request.nature)) {
                return restricted.resolve(request);
            }
            throw notRead(request == null ? null : request.uri);
        });
        config.setUnparsedTextURIResolver((uri, encoding, cfg) -> {
            throw notRead(String.valueOf(uri));
        });
        config.setCollectionFinder((context, uri) -> {
            throw notRead(uri);
        });
        config.setConfigurationProperty(net.sf.saxon.lib.Feature.ENVIRONMENT_VARIABLE_RESOLVER, XsltSandbox.NO_ENVIRONMENT);
    }

    /** @return whether {@code message} reports a read refused by {@link #selfContained} */
    public static boolean isNotRead(String message) {
        return message != null && message.contains(NOT_READ);
    }

    private static net.sf.saxon.trans.XPathException notRead(String uri) {
        return new net.sf.saxon.trans.XPathException(NOT_READ + ": " + uri, "FODC0002");
    }

    /**
     * A collection finder that checks the collection's URI and, before anything is fetched, the URI of every member:
     * a catalog file ({@code <collection><doc href="…"/></collection>}) may list any address. The
     * {@code parser=} parameter, which makes Saxon instantiate a class by name, is refused.
     */
    static net.sf.saxon.lib.CollectionFinder guardCollections(net.sf.saxon.lib.CollectionFinder finder,
            java.util.function.Predicate<String> allowed,
            java.util.function.Function<String, net.sf.saxon.trans.XPathException> refusal) {
        return (context, uri) -> {
            if (uri != null && (!allowed.test(uri) || PARSER_PARAMETER.matcher(uri).find())) {
                throw refusal.apply(uri);
            }
            net.sf.saxon.lib.ResourceCollection found = finder.findCollection(context, uri);
            if (found != null) {
                java.util.Iterator<String> members = found.getResourceURIs(context);
                while (members.hasNext()) {
                    String member = members.next();
                    if (!allowed.test(member)) {
                        throw refusal.apply(member);
                    }
                }
            }
            return found;
        };
    }

    private static final java.util.regex.Pattern PARSER_PARAMETER =
            java.util.regex.Pattern.compile("[?;&]\\s*parser\\s*=", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** Whether the target of {@code request}, resolved against its base URI when relative, is local. */
    private static boolean isLocalRequest(net.sf.saxon.lib.ResourceRequest request) {
        if (request.uri != null && !request.uri.isBlank()) {
            if (hasScheme(request.uri) || request.baseUri == null || request.baseUri.isBlank()) {
                return LocalUris.isLocal(request.uri);
            }
            return LocalUris.isLocal(request.uri) && LocalUris.isLocal(request.baseUri);
        }
        if (request.relativeUri != null && hasScheme(request.relativeUri)) {
            return LocalUris.isLocal(request.relativeUri);
        }
        return (request.relativeUri == null || LocalUris.isLocal(request.relativeUri))
                && (request.baseUri == null || request.baseUri.isBlank() || LocalUris.isLocal(request.baseUri));
    }

    private static boolean hasScheme(String uri) {
        return uri.strip().matches("(?s)^[A-Za-z][A-Za-z0-9+.-]*:.*");
    }
}
